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
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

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
        responses.add(new Response(status, "application/json", body));
    }

    /**
     * Enqueues a server-sent event response.
     *
     * @param body complete event stream
     */
    public void enqueueEventStream(final String body) {
        responses.add(new Response(HTTP_OK, "text/event-stream", body));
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
        final byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", response.contentType());
        exchange.sendResponseHeaders(response.status(), bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    /** Captured provider request. */
    public record Request(String method, String path, String body) {
    }

    private record Response(int status, String contentType, String body) {
    }
}
