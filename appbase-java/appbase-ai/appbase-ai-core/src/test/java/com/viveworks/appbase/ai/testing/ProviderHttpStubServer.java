/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.viveworks.appbase.ai.testing;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Loopback HTTP stub used to exercise official provider SDK serialization and parsing.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ProviderHttpStubServer implements AutoCloseable {

    private static final int NO_DELAY_SECONDS = 0;
    private static final int HTTP_OK = 200;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;
    private static final long PROBE_TIMEOUT_SECONDS = 5L;
    private static final long HEARTBEAT_DELAY_MILLIS = 20L;

    private final HttpServer server;
    private final Queue<Response> responses = new ConcurrentLinkedQueue<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    /** Starts a loopback server on an ephemeral port. */
    public ProviderHttpStubServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", this::handle);
            server.start();
        } catch (IOException exception) {
            throw new IllegalStateException("could not start provider HTTP stub", exception);
        }
    }

    /**
     * Enqueues a JSON response.
     *
     * @param status HTTP status
     * @param body response JSON
     */
    public void enqueueJson(final int status, final String body) {
        enqueueJson(status, Map.of(), body);
    }

    /**
     * Enqueues a JSON response with explicit response headers.
     *
     * @param status HTTP status
     * @param headers response headers
     * @param body response JSON
     */
    public void enqueueJson(final int status, final Map<String, String> headers,
                            final String body)
    {
        responses.add(new Response(status, "application/json", headers, body, null));
    }

    /**
     * Enqueues a server-sent event response.
     *
     * @param body complete event stream
     */
    public void enqueueEventStream(final String body) {
        responses.add(new Response(HTTP_OK, "text/event-stream", Map.of(), body, null));
    }

    /**
     * Enqueues an incomplete JSON response that detects when the client closes its HTTP call.
     *
     * @return cancellation probe for the queued response
     */
    public CancellationProbe enqueueCancellableJson() {
        final CancellationProbe probe = new CancellationProbe();
        responses.add(new Response(HTTP_OK, "application/json", Map.of(), " ", probe));
        return probe;
    }

    /**
     * Enqueues an open event stream that detects when the client closes its HTTP stream.
     *
     * @return cancellation probe for the queued response
     */
    public CancellationProbe enqueueCancellableEventStream() {
        final CancellationProbe probe = new CancellationProbe();
        responses.add(new Response(HTTP_OK, "text/event-stream", Map.of(),
                ": keep-alive\n\n", probe));
        return probe;
    }

    /**
     * Returns the server origin without an API-version suffix.
     *
     * @return loopback server origin
     */
    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * Returns captured requests in arrival order.
     *
     * @return immutable captured requests
     */
    public List<Request> requests() {
        return List.copyOf(requests);
    }

    @Override
    public void close() {
        server.stop(NO_DELAY_SECONDS);
    }

    private void handle(final HttpExchange exchange) throws IOException {
        final Response response = responses.poll();
        if (response == null) {
            exchange.sendResponseHeaders(HTTP_INTERNAL_SERVER_ERROR, 0);
            exchange.close();
            return;
        }
        requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
        exchange.getResponseHeaders().set("Content-Type", response.contentType());
        response.headers().forEach((name, value) ->
                exchange.getResponseHeaders().set(name, value));
        if (response.cancellationProbe() == null) {
            final byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(response.status(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        } else {
            handleCancellable(exchange, response);
        }
    }

    private void handleCancellable(final HttpExchange exchange, final Response response)
            throws IOException
    {
        exchange.sendResponseHeaders(response.status(), 0);
        response.cancellationProbe().requestStarted.countDown();
        final byte[] heartbeat = response.body().getBytes(StandardCharsets.UTF_8);
        try {
            while (true) {
                exchange.getResponseBody().write(heartbeat);
                exchange.getResponseBody().flush();
                Thread.sleep(HEARTBEAT_DELAY_MILLIS);
            }
        } catch (IOException exception) {
            response.cancellationProbe().connectionClosed.countDown();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("provider HTTP cancellation probe interrupted", exception);
        } finally {
            exchange.close();
        }
    }

    /**
     * Captured provider request.
     *
     * @param method HTTP method
     * @param path request path
     * @param body request body
     */
    public record Request(String method, String path, String body) {
    }

    /** Observes an in-flight loopback request and its client-side connection closure. */
    public static final class CancellationProbe {

        private final CountDownLatch requestStarted = new CountDownLatch(1);
        private final CountDownLatch connectionClosed = new CountDownLatch(1);

        /** Waits until the official SDK has opened the loopback request. */
        public void awaitRequestStarted() {
            await(requestStarted, "official SDK did not open the loopback request");
        }

        /** Waits until cancellation closes the official SDK HTTP connection. */
        public void awaitConnectionClosed() {
            await(connectionClosed, "cancellation did not close the SDK HTTP connection");
        }

        private static void await(final CountDownLatch latch, final String message) {
            try {
                if (!latch.await(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new AssertionError(message);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for cancellation", exception);
            }
        }
    }

    private record Response(int status, String contentType, Map<String, String> headers,
                            String body, CancellationProbe cancellationProbe)
    {
    }
}
