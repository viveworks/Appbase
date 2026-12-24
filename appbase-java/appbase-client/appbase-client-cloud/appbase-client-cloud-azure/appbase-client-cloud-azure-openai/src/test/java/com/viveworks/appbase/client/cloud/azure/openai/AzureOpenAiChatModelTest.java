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

package com.viveworks.appbase.client.cloud.azure.openai;

import com.openai.core.http.Headers;
import com.openai.errors.InternalServerException;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.completions.CompletionUsage;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.client.NeutralCloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * This leaf's own fixture-based test, mirroring {@code VertexAiChatModelTest}'s structure. Covers
 * {@code complete()} end to end: success, malformed response, representative provider-failure
 * status mappings, timeout, and cancellation reaching the transport.
 *
 * <p>Unlike the GCP Vertex AI and AWS Bedrock leaves, {@code stream()}'s full successful
 * content-iteration path IS exercised here: the SDK's {@link com.openai.core.http.AsyncStreamResponse}
 * is a plain, undocumented-constructor-free interface, so {@link FakeAsyncStreamResponse} can
 * drive real chunk delivery through the real {@link com.openai.core.http.AsyncStreamResponse.Handler}
 * callbacks this leaf registers.
 */
class AzureOpenAiChatModelTest {

    private static final String MODEL = "gpt-4o";
    private static final ChatRequest REQUEST = new ChatRequest("req-1", MODEL,
            List.of(new ChatMessage(ChatRole.SYSTEM, "be terse", Map.of()),
                    new ChatMessage(ChatRole.USER, "hello", Map.of())),
            Map.of());

    @Test
    void completeMapsASuccessfulChatCompletion() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(params ->
                CompletableFuture.completedFuture(successResponse("hi there")));

        StepVerifier.create(model.complete(REQUEST))
                .expectNextMatches(response -> response.message().content().equals("hi there") &&
                        response.message().role() == ChatRole.ASSISTANT &&
                        response.finishReason() == com.viveworks.appbase.ai.FinishReason.STOP &&
                        response.usage().inputTokens() == 3 && response.usage().outputTokens() == 2)
                .verifyComplete();
    }

    @Test
    void completeMapsAContentFilteredChatCompletion() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(params ->
                CompletableFuture.completedFuture(contentFilteredResponse("partial")));

        StepVerifier.create(model.complete(REQUEST))
                .expectNextMatches(response ->
                        response.finishReason() == com.viveworks.appbase.ai.FinishReason.CONTENT_FILTER)
                .verifyComplete();
    }

    @Test
    void completeReportsInvalidResponseForMalformedOutput() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(params ->
                CompletableFuture.completedFuture(successResponse("")));

        verifyFailure(model.complete(REQUEST), ChatErrorCode.INVALID_RESPONSE, false);
    }

    @Test
    void completeMapsAnAuthorizationFailure() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(params -> {
            final CompletableFuture<ChatCompletion> future = new CompletableFuture<>();
            future.completeExceptionally(statusException(403));
            return future;
        });

        verifyFailure(model.complete(REQUEST), ChatErrorCode.AUTHORIZATION, false);
    }

    @Test
    void completeMapsAThrottledFailureAsRetryable() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(params -> {
            final CompletableFuture<ChatCompletion> future = new CompletableFuture<>();
            future.completeExceptionally(statusException(429));
            return future;
        });

        verifyFailure(model.complete(REQUEST), ChatErrorCode.THROTTLED, true);
    }

    @Test
    void completeTimesOutWhenTheDeadlineElapses() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(
                AiCloudCallDeadline.of(Duration.ofMillis(20)), params -> new CompletableFuture<>());

        verifyFailure(model.complete(REQUEST), ChatErrorCode.TIMEOUT, true);
    }

    @Test
    void completeCancellationReachesTheTransport() {
        final AtomicReference<CompletableFuture<ChatCompletion>> captured = new AtomicReference<>();
        final AzureOpenAiChatModel model = modelForCreateChatCompletion(params -> {
            final CompletableFuture<ChatCompletion> future = new CompletableFuture<>();
            captured.set(future);
            return future;
        });

        StepVerifier.create(model.complete(REQUEST)).thenCancel().verify();
        Assertions.assertTrue(captured.get().isCancelled(),
                "completion cancellation must reach the provider transport");
    }

    @Test
    void streamMapsASynchronousOpenFailure() {
        final AzureOpenAiChatModel model = modelForCreateChatCompletionStreaming(params -> {
            throw statusException(500);
        });

        StepVerifier.create(model.stream(REQUEST)).expectErrorSatisfies(error -> {
            final ChatProviderException exception = Assertions.assertInstanceOf(
                    ChatProviderException.class, error);
            Assertions.assertEquals(ChatErrorCode.PROVIDER_UNAVAILABLE, exception.errorCode());
            Assertions.assertTrue(exception.retryable());
        }).verify();
    }

    @Test
    void streamMapsAFailureDeliveredThroughOnComplete() {
        final AtomicReference<FakeAsyncStreamResponse<ChatCompletionChunk>> captured = new AtomicReference<>();
        final AzureOpenAiChatModel model = modelForCreateChatCompletionStreaming(params -> {
            final FakeAsyncStreamResponse<ChatCompletionChunk> response = new FakeAsyncStreamResponse<>();
            captured.set(response);
            return response;
        });

        StepVerifier.create(model.stream(REQUEST))
                .then(() -> captured.get().completeExceptionally(statusException(500)))
                .expectErrorSatisfies(error -> {
                    final ChatProviderException exception = Assertions.assertInstanceOf(
                            ChatProviderException.class, error);
                    Assertions.assertEquals(ChatErrorCode.PROVIDER_UNAVAILABLE, exception.errorCode());
                    Assertions.assertTrue(exception.retryable());
                }).verify();
    }

    @Test
    void streamReportsInvalidResponseWhenCompletedWithoutATerminalChunk() {
        final AtomicReference<FakeAsyncStreamResponse<ChatCompletionChunk>> captured = new AtomicReference<>();
        final AzureOpenAiChatModel model = modelForCreateChatCompletionStreaming(params -> {
            final FakeAsyncStreamResponse<ChatCompletionChunk> response = new FakeAsyncStreamResponse<>();
            captured.set(response);
            return response;
        });

        StepVerifier.create(model.stream(REQUEST))
                .then(() -> captured.get().complete())
                .expectErrorSatisfies(error -> {
                    final ChatProviderException exception = Assertions.assertInstanceOf(
                            ChatProviderException.class, error);
                    Assertions.assertEquals(ChatErrorCode.INVALID_RESPONSE, exception.errorCode());
                    Assertions.assertFalse(exception.retryable());
                }).verify();
    }

    @Test
    void streamCancellationReachesTheTransportBeforeAnyChunkArrives() {
        final AtomicReference<FakeAsyncStreamResponse<ChatCompletionChunk>> captured = new AtomicReference<>();
        final AzureOpenAiChatModel model = modelForCreateChatCompletionStreaming(params -> {
            final FakeAsyncStreamResponse<ChatCompletionChunk> response = new FakeAsyncStreamResponse<>();
            captured.set(response);
            return response;
        });

        StepVerifier.create(model.stream(REQUEST), 0).thenCancel().verify();
        Assertions.assertTrue(captured.get().isClosed(),
                "stream cancellation must close the provider transport");
    }

    @Test
    void streamMapsASuccessfulChunkSequence() {
        final AtomicReference<FakeAsyncStreamResponse<ChatCompletionChunk>> captured = new AtomicReference<>();
        final AzureOpenAiChatModel model = modelForCreateChatCompletionStreaming(params -> {
            final FakeAsyncStreamResponse<ChatCompletionChunk> response = new FakeAsyncStreamResponse<>();
            captured.set(response);
            return response;
        });

        StepVerifier.create(model.stream(REQUEST))
                .then(() -> captured.get().emit(deltaChunk("hi ")))
                .assertNext(chunk -> {
                    Assertions.assertEquals("hi ", chunk.content());
                    Assertions.assertTrue(chunk.finishReason().isEmpty());
                })
                .then(() -> captured.get().emit(deltaChunk("there")))
                .assertNext(chunk -> {
                    Assertions.assertEquals("there", chunk.content());
                    Assertions.assertTrue(chunk.finishReason().isEmpty());
                })
                .then(() -> captured.get().emit(terminalChunk()))
                .assertNext(chunk -> Assertions.assertEquals(
                        com.viveworks.appbase.ai.FinishReason.STOP, chunk.finishReason().orElseThrow()))
                .verifyComplete();
        Assertions.assertTrue(captured.get().isClosed(), "a terminal chunk must close the provider transport");
    }

    @Test
    void streamMapsAContentFilteredTerminalChunk() {
        final AtomicReference<FakeAsyncStreamResponse<ChatCompletionChunk>> captured = new AtomicReference<>();
        final AzureOpenAiChatModel model = modelForCreateChatCompletionStreaming(params -> {
            final FakeAsyncStreamResponse<ChatCompletionChunk> response = new FakeAsyncStreamResponse<>();
            captured.set(response);
            return response;
        });

        StepVerifier.create(model.stream(REQUEST))
                .then(() -> captured.get().emit(contentFilteredTerminalChunk()))
                .assertNext(chunk -> Assertions.assertEquals(
                        com.viveworks.appbase.ai.FinishReason.CONTENT_FILTER, chunk.finishReason().orElseThrow()))
                .verifyComplete();
    }

    private void verifyFailure(final Mono<ChatResponse> result, final ChatErrorCode code, final boolean retryable) {
        StepVerifier.create(result).expectErrorSatisfies(error -> {
            final ChatProviderException failure = Assertions.assertInstanceOf(ChatProviderException.class, error);
            Assertions.assertEquals(code, failure.errorCode());
            Assertions.assertEquals(retryable, failure.retryable());
        }).verify();
    }

    private static ChatCompletion successResponse(final String text) {
        return ChatCompletion.builder()
                .id("id-1")
                .created(1L)
                .model(MODEL)
                .choices(List.of(ChatCompletion.Choice.builder()
                        .index(0L)
                        .finishReason(ChatCompletion.Choice.FinishReason.STOP)
                        .message(ChatCompletionMessage.builder().content(text).build())
                        .build()))
                .usage(CompletionUsage.builder().promptTokens(3L).completionTokens(2L).totalTokens(5L).build())
                .build();
    }

    private static ChatCompletion contentFilteredResponse(final String text) {
        return ChatCompletion.builder()
                .id("id-1")
                .created(1L)
                .model(MODEL)
                .choices(List.of(ChatCompletion.Choice.builder()
                        .index(0L)
                        .finishReason(ChatCompletion.Choice.FinishReason.CONTENT_FILTER)
                        .message(ChatCompletionMessage.builder().content(text).build())
                        .build()))
                .usage(CompletionUsage.builder().promptTokens(3L).completionTokens(2L).totalTokens(5L).build())
                .build();
    }

    private static ChatCompletionChunk deltaChunk(final String text) {
        return ChatCompletionChunk.builder()
                .id("chunk-1")
                .created(1L)
                .model(MODEL)
                .choices(List.of(ChatCompletionChunk.Choice.builder()
                        .index(0L)
                        .delta(ChatCompletionChunk.Choice.Delta.builder().content(text).build())
                        .build()))
                .build();
    }

    private static ChatCompletionChunk terminalChunk() {
        return ChatCompletionChunk.builder()
                .id("chunk-1")
                .created(1L)
                .model(MODEL)
                .choices(List.of(ChatCompletionChunk.Choice.builder()
                        .index(0L)
                        .delta(ChatCompletionChunk.Choice.Delta.builder().build())
                        .finishReason(ChatCompletionChunk.Choice.FinishReason.STOP)
                        .build()))
                .build();
    }

    private static ChatCompletionChunk contentFilteredTerminalChunk() {
        return ChatCompletionChunk.builder()
                .id("chunk-1")
                .created(1L)
                .model(MODEL)
                .choices(List.of(ChatCompletionChunk.Choice.builder()
                        .index(0L)
                        .delta(ChatCompletionChunk.Choice.Delta.builder().build())
                        .finishReason(ChatCompletionChunk.Choice.FinishReason.CONTENT_FILTER)
                        .build()))
                .build();
    }

    private static InternalServerException statusException(final int status) {
        return InternalServerException.builder().statusCode(status).headers(Headers.builder().build()).build();
    }

    private AzureOpenAiChatModel modelForCreateChatCompletion(
            final FakeAzureOpenAiChatClient.CreateChatCompletionCall onCreateChatCompletion)
    {
        return modelForCreateChatCompletion(AiCloudCallDeadline.of(Duration.ofSeconds(30)), onCreateChatCompletion);
    }

    private AzureOpenAiChatModel modelForCreateChatCompletion(final AiCloudCallDeadline deadline,
            final FakeAzureOpenAiChatClient.CreateChatCompletionCall onCreateChatCompletion)
    {
        final FakeAzureOpenAiChatClient client = FakeAzureOpenAiChatClient.forCreateChatCompletion(
                onCreateChatCompletion);
        return newModel(client, deadline);
    }

    private AzureOpenAiChatModel modelForCreateChatCompletionStreaming(
            final FakeAzureOpenAiChatClient.CreateChatCompletionStreamingCall onCreateChatCompletionStreaming)
    {
        final FakeAzureOpenAiChatClient client = FakeAzureOpenAiChatClient.forCreateChatCompletionStreaming(
                onCreateChatCompletionStreaming);
        return newModel(client, AiCloudCallDeadline.of(Duration.ofSeconds(30)));
    }

    private AzureOpenAiChatModel newModel(final FakeAzureOpenAiChatClient client, final AiCloudCallDeadline deadline) {
        final AiCloudClientScope<AzureOpenAiChatClient> scope =
                new AiCloudClientScope<>(new NeutralCloudClientFactory<>(reference -> client),
                        new CloudCredentialReference(CloudProvider.AZURE, "tenant-1", "azure-openai-default"));
        return new AzureOpenAiChatModel(scope, deadline, new AzureOpenAiRetryClassifier(), MODEL, 500);
    }
}
