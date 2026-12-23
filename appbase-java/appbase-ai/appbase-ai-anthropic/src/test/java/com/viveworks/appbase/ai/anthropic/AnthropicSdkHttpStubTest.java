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

package com.viveworks.appbase.ai.anthropic;

import com.anthropic.client.AnthropicClientAsync;
import com.anthropic.client.okhttp.AnthropicOkHttpClientAsync;
import com.anthropic.core.http.AsyncStreamResponse;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.testing.ProviderHttpStubServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

class AnthropicSdkHttpStubTest {

    private static final int HTTP_OK = 200;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_SERVICE_UNAVAILABLE = 503;
    private static final String MODEL = "claude-test";
    private static final ChatRequest REQUEST = new ChatRequest("request-1", MODEL,
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    private static final TokenUsage USAGE = new TokenUsage(7, 5);

    @Test
    void translatesOfficialSdkHttpCompletionStreamAndError() {
        try (ProviderHttpStubServer stub = new ProviderHttpStubServer()) {
            final AnthropicClientAsync client = client(stub);
            try {
                stub.enqueueJson(HTTP_OK, completionJson());
                stub.enqueueEventStream(streamEvents());
                stub.enqueueJson(HTTP_UNAUTHORIZED, errorJson());
                final ChatModel model = new AnthropicChatModel(
                        new AnthropicSdkAsyncTransport(client), MODEL, 64);

                StepVerifier.create(model.complete(REQUEST))
                        .expectNext(new ChatResponse("request-1",
                                new ChatMessage(ChatRole.ASSISTANT, "hello back", Map.of()),
                                FinishReason.STOP, USAGE, Map.of()))
                        .verifyComplete();
                StepVerifier.create(model.stream(REQUEST))
                        .expectNextSequence(expectedChunks())
                        .verifyComplete();
                StepVerifier.create(model.complete(REQUEST))
                        .expectErrorSatisfies(AnthropicSdkHttpStubTest::assertAuthenticationFailure)
                        .verify();

                Assertions.assertEquals(3, stub.requests().size());
                Assertions.assertEquals("/v1/messages", stub.requests().getFirst().path());
                Assertions.assertTrue(stub.requests().get(1).body()
                        .contains("\"stream\":true"));
            } finally {
                client.close();
            }
        }
    }

    @Test
    void extractsRetryAfterAcrossOfficialSdkHttpErrors() {
        try (ProviderHttpStubServer stub = new ProviderHttpStubServer()) {
            final AnthropicClientAsync client = client(stub);
            try {
                stub.enqueueJson(HTTP_TOO_MANY_REQUESTS, Map.of("Retry-After", "3"), errorJson());
                stub.enqueueJson(HTTP_SERVICE_UNAVAILABLE, Map.of("Retry-After", "5"),
                        errorJson());
                final ChatModel model = new AnthropicChatModel(
                        new AnthropicSdkAsyncTransport(client), MODEL, 64);

                assertProviderFailure(model, ChatErrorCode.THROTTLED, Duration.ofSeconds(3));
                assertProviderFailure(model, ChatErrorCode.PROVIDER_UNAVAILABLE,
                        Duration.ofSeconds(5));
                Assertions.assertEquals(2, stub.requests().size());
            } finally {
                client.close();
            }
        }
    }

    @Test
    void cancellationCancelsOfficialSdkHttpCompletionFuture() {
        try (ProviderHttpStubServer stub = new ProviderHttpStubServer()) {
            final AnthropicClientAsync client = client(stub);
            try {
                final CompletionProbeTransport transport = new CompletionProbeTransport(client);
                final ChatModel model = new AnthropicChatModel(transport, MODEL, 64);
                final ProviderHttpStubServer.CancellationProbe completion =
                        stub.enqueueCancellableJson();
                StepVerifier.create(model.complete(REQUEST))
                        .then(completion::awaitRequestStarted)
                        .thenCancel()
                        .verify();
                Assertions.assertTrue(transport.completion().isCancelled(),
                        "neutral cancellation must cancel the official SDK completion future");
                Assertions.assertEquals(1, stub.requests().size());
            } finally {
                client.close();
            }
        }
    }

    @Test
    void cancellationClosesOfficialSdkHttpStream() {
        try (ProviderHttpStubServer stub = new ProviderHttpStubServer()) {
            final AnthropicClientAsync client = client(stub);
            try {
                final CompletionProbeTransport transport = new CompletionProbeTransport(client);
                final ChatModel model = new AnthropicChatModel(transport, MODEL, 64);
                final ProviderHttpStubServer.CancellationProbe stream =
                        stub.enqueueCancellableEventStream();
                StepVerifier.create(model.stream(REQUEST))
                        .then(stream::awaitRequestStarted)
                        .thenCancel()
                        .verify();
                Assertions.assertTrue(transport.streamClosed(),
                        "neutral cancellation must close the official SDK stream resource");
                stream.awaitConnectionClosed();
                Assertions.assertEquals(1, stub.requests().size());
            } finally {
                client.close();
            }
        }
    }

    private static AnthropicClientAsync client(final ProviderHttpStubServer stub) {
        return AnthropicOkHttpClientAsync.builder()
                .baseUrl(stub.baseUrl())
                .apiKey("test-key")
                .maxRetries(0)
                .build();
    }

    private static void assertAuthenticationFailure(final Throwable error) {
        final ChatProviderException failure =
                Assertions.assertInstanceOf(ChatProviderException.class, error);
        Assertions.assertEquals(ChatErrorCode.AUTHENTICATION, failure.errorCode());
        Assertions.assertFalse(failure.retryable());
        Assertions.assertFalse(failure.toString().contains("secret upstream detail"));
    }

    private static void assertProviderFailure(final ChatModel model, final ChatErrorCode code,
                                              final Duration delay)
    {
        StepVerifier.create(model.complete(REQUEST)).expectErrorSatisfies(error -> {
            final ChatProviderException failure =
                    Assertions.assertInstanceOf(ChatProviderException.class, error);
            Assertions.assertEquals(code, failure.errorCode());
            Assertions.assertTrue(failure.retryable());
            Assertions.assertEquals(delay, failure.retryDirective().delay().orElseThrow());
        }).verify();
    }

    private static List<ChatChunk> expectedChunks() {
        return List.of(
                new ChatChunk("request-1", 0, "hello ", Optional.empty(), Optional.empty(),
                        Map.of()),
                new ChatChunk("request-1", 1, "back", Optional.empty(), Optional.empty(),
                        Map.of()),
                new ChatChunk("request-1", 2, "", Optional.of(FinishReason.STOP),
                        Optional.of(USAGE), Map.of()));
    }

    private static String completionJson() {
        return """
                {"id":"msg-test","type":"message","role":"assistant","model":"claude-test",
                "content":[{"type":"text","text":"hello back"}],"stop_reason":"end_turn",
                "stop_sequence":null,"usage":{"input_tokens":7,"output_tokens":5}}
                """;
    }

    private static String streamEvents() {
        return String.join("\n",
                "event: message_start",
                "data: {\"type\":\"message_start\",\"message\":{\"id\":\"msg-test\"," +
                        "\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-test\"," +
                        "\"content\":[],\"stop_reason\":null,\"stop_sequence\":null," +
                        "\"usage\":{\"input_tokens\":7,\"output_tokens\":0}}}",
                "",
                "event: content_block_delta",
                "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{" +
                        "\"type\":\"text_delta\",\"text\":\"hello \"}}",
                "",
                "event: content_block_delta",
                "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{" +
                        "\"type\":\"text_delta\",\"text\":\"back\"}}",
                "",
                "event: message_delta",
                "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"," +
                        "\"stop_sequence\":null},\"usage\":{\"output_tokens\":5}}",
                "",
                "event: message_stop",
                "data: {\"type\":\"message_stop\"}",
                "",
                "");
    }

    private static String errorJson() {
        return """
                {"type":"error","error":{"type":"authentication_error",
                "message":"secret upstream detail"}}
                """;
    }

    private static final class CompletionProbeTransport implements AnthropicAsyncTransport {

        private final AnthropicSdkAsyncTransport delegate;
        private final AtomicReference<CompletableFuture<Message>> completion =
                new AtomicReference<>();
        private final AtomicBoolean streamClosed = new AtomicBoolean();

        private CompletionProbeTransport(final AnthropicClientAsync client) {
            delegate = new AnthropicSdkAsyncTransport(client);
        }

        @Override
        public CompletableFuture<Message> complete(final MessageCreateParams params) {
            final CompletableFuture<Message> call = delegate.complete(params);
            completion.set(call);
            return call;
        }

        @Override
        public AsyncStreamResponse<RawMessageStreamEvent> stream(
                final MessageCreateParams params)
        {
            final AsyncStreamResponse<RawMessageStreamEvent> response = delegate.stream(params);
            return new AsyncStreamResponse<>() {
                @Override
                public AsyncStreamResponse<RawMessageStreamEvent> subscribe(
                        final Handler<? super RawMessageStreamEvent> handler)
                {
                    response.subscribe(handler);
                    return this;
                }

                @Override
                public AsyncStreamResponse<RawMessageStreamEvent> subscribe(
                        final Handler<? super RawMessageStreamEvent> handler,
                        final java.util.concurrent.Executor executor)
                {
                    response.subscribe(handler, executor);
                    return this;
                }

                @Override
                public CompletableFuture<Void> onCompleteFuture() {
                    return response.onCompleteFuture();
                }

                @Override
                public void close() {
                    streamClosed.set(true);
                    response.close();
                }
            };
        }

        private CompletableFuture<Message> completion() {
            return completion.get();
        }

        private boolean streamClosed() {
            return streamClosed.get();
        }
    }
}
