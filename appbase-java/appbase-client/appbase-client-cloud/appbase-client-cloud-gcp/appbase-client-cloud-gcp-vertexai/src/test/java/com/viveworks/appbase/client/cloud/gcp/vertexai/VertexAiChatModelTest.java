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

package com.viveworks.appbase.client.cloud.gcp.vertexai;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;
import com.google.genai.types.Candidate;
import com.google.genai.types.Content;
import com.google.genai.types.FinishReason;
import com.google.genai.types.GenerateContentResponse;
import com.google.genai.types.GenerateContentResponseUsageMetadata;
import com.google.genai.types.Part;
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
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * This leaf's own fixture-based test -- not the shared {@code ProviderLeafConformance} kit, for
 * the same reason {@code BedrockChatModelTest} does not reuse it (see {@link VertexAiRetryClassifier}'s
 * javadoc). Covers {@code complete()} end to end: success, malformed response, a representative
 * provider-failure status mapping, timeout, and cancellation reaching the transport.
 *
 * <p><b>Disclosed gap:</b> {@code stream()}'s successful content iteration path (the blocking
 * {@code com.google.genai.ResponseStream} iterator {@link VertexAiChatModel} drives) is
 * exercised by code review and compilation only this increment, not by an executed test -- its
 * constructor is undocumented by the SDK's published javadoc, so a hand-built fixture instance
 * could not safely be constructed without the ability to compile locally first. {@code stream()}'s
 * synchronous-acquisition-failure mapping and pre-iteration cancellation, which do not depend on
 * constructing that type, are covered below.
 */
class VertexAiChatModelTest {

    private static final String MODEL = "gemini-2.5-flash";
    private static final ChatRequest REQUEST = new ChatRequest("req-1", MODEL,
            List.of(new ChatMessage(ChatRole.SYSTEM, "be terse", Map.of()),
                    new ChatMessage(ChatRole.USER, "hello", Map.of())),
            Map.of());

    @Test
    void completeMapsASuccessfulGenerateContentResponse() {
        final VertexAiChatModel model = modelForGenerateContent((reqModel, contents, config) ->
                CompletableFuture.completedFuture(GenerateContentResponse.builder()
                        .candidates(Candidate.builder()
                                .content(Content.fromParts(Part.fromText("hi there")))
                                .finishReason(new FinishReason(FinishReason.Known.STOP))
                                .build())
                        .usageMetadata(GenerateContentResponseUsageMetadata.builder()
                                .promptTokenCount(3)
                                .candidatesTokenCount(2)
                                .build())
                        .build()));

        StepVerifier.create(model.complete(REQUEST))
                .expectNextMatches(response -> response.message().content().equals("hi there") &&
                        response.message().role() == ChatRole.ASSISTANT &&
                        response.finishReason() == com.viveworks.appbase.ai.FinishReason.STOP &&
                        response.usage().inputTokens() == 3 && response.usage().outputTokens() == 2)
                .verifyComplete();
    }

    @Test
    void completeReportsInvalidResponseForMalformedOutput() {
        final VertexAiChatModel model = modelForGenerateContent((reqModel, contents, config) ->
                CompletableFuture.completedFuture(GenerateContentResponse.builder()
                        .candidates(Candidate.builder()
                                .content(Content.fromParts(Part.fromText("")))
                                .finishReason(new FinishReason(FinishReason.Known.STOP))
                                .build())
                        .usageMetadata(GenerateContentResponseUsageMetadata.builder()
                                .promptTokenCount(1)
                                .candidatesTokenCount(0)
                                .build())
                        .build()));

        verifyFailure(model.complete(REQUEST), ChatErrorCode.INVALID_RESPONSE, false);
    }

    @Test
    void completeMapsAnAuthorizationFailure() {
        final VertexAiChatModel model = modelForGenerateContent((reqModel, contents, config) -> {
            final CompletableFuture<GenerateContentResponse> future = new CompletableFuture<>();
            future.completeExceptionally(new ClientException(403, "PERMISSION_DENIED", "access denied"));
            return future;
        });

        verifyFailure(model.complete(REQUEST), ChatErrorCode.AUTHORIZATION, false);
    }

    @Test
    void completeMapsAThrottledFailureAsRetryable() {
        final VertexAiChatModel model = modelForGenerateContent((reqModel, contents, config) -> {
            final CompletableFuture<GenerateContentResponse> future = new CompletableFuture<>();
            future.completeExceptionally(new ClientException(429, "RESOURCE_EXHAUSTED", "throttled"));
            return future;
        });

        verifyFailure(model.complete(REQUEST), ChatErrorCode.THROTTLED, true);
    }

    @Test
    void completeTimesOutWhenTheDeadlineElapses() {
        final VertexAiChatModel model = modelForGenerateContent(
                AiCloudCallDeadline.of(Duration.ofMillis(20)),
                (reqModel, contents, config) -> new CompletableFuture<>());

        verifyFailure(model.complete(REQUEST), ChatErrorCode.TIMEOUT, true);
    }

    @Test
    void completeCancellationReachesTheTransport() {
        final AtomicReference<CompletableFuture<GenerateContentResponse>> captured = new AtomicReference<>();
        final VertexAiChatModel model = modelForGenerateContent((reqModel, contents, config) -> {
            final CompletableFuture<GenerateContentResponse> future = new CompletableFuture<>();
            captured.set(future);
            return future;
        });

        StepVerifier.create(model.complete(REQUEST)).thenCancel().verify();
        Assertions.assertTrue(captured.get().isCancelled(),
                "completion cancellation must reach the provider transport");
    }

    @Test
    void streamMapsAProviderFailure() {
        final VertexAiChatModel model = modelForGenerateContentStream((reqModel, contents, config) -> {
            final CompletableFuture<com.google.genai.ResponseStream<GenerateContentResponse>> future =
                    new CompletableFuture<>();
            future.completeExceptionally(new ServerException(500, "INTERNAL", "internal error"));
            return future;
        });

        StepVerifier.create(model.stream(REQUEST)).expectErrorSatisfies(error -> {
            final ChatProviderException exception = Assertions.assertInstanceOf(
                    ChatProviderException.class, error);
            Assertions.assertEquals(ChatErrorCode.PROVIDER_UNAVAILABLE, exception.errorCode());
            Assertions.assertTrue(exception.retryable());
        }).verify();
    }

    @Test
    void streamCancellationReachesTheTransportBeforeTheStreamHandleArrives() {
        final AtomicReference<CompletableFuture<com.google.genai.ResponseStream<GenerateContentResponse>>> captured =
                new AtomicReference<>();
        final VertexAiChatModel model = modelForGenerateContentStream((reqModel, contents, config) -> {
            final CompletableFuture<com.google.genai.ResponseStream<GenerateContentResponse>> future =
                    new CompletableFuture<>();
            captured.set(future);
            return future;
        });

        StepVerifier.create(model.stream(REQUEST), 0).thenCancel().verify();
        Assertions.assertTrue(captured.get().isCancelled(),
                "stream cancellation must close the provider transport before the stream handle arrives");
    }

    private void verifyFailure(final reactor.core.publisher.Mono<ChatResponse> result,
                               final ChatErrorCode code, final boolean retryable)
    {
        StepVerifier.create(result).expectErrorSatisfies(error -> {
            final ChatProviderException failure = Assertions.assertInstanceOf(
                    ChatProviderException.class, error);
            Assertions.assertEquals(code, failure.errorCode());
            Assertions.assertEquals(retryable, failure.retryable());
            Assertions.assertFalse(failure.toString().contains("denied"));
            Assertions.assertFalse(failure.toString().contains("throttled"));
        }).verify();
    }

    private VertexAiChatModel modelForGenerateContent(
            final FakeVertexAiGenerativeClient.GenerateContentCall onGenerateContent)
    {
        return modelForGenerateContent(AiCloudCallDeadline.of(Duration.ofSeconds(30)), onGenerateContent);
    }

    private VertexAiChatModel modelForGenerateContent(final AiCloudCallDeadline deadline,
            final FakeVertexAiGenerativeClient.GenerateContentCall onGenerateContent)
    {
        final FakeVertexAiGenerativeClient client = FakeVertexAiGenerativeClient.forGenerateContent(onGenerateContent);
        return newModel(client, deadline);
    }

    private VertexAiChatModel modelForGenerateContentStream(
            final FakeVertexAiGenerativeClient.GenerateContentStreamCall onGenerateContentStream)
    {
        final FakeVertexAiGenerativeClient client =
                FakeVertexAiGenerativeClient.forGenerateContentStream(onGenerateContentStream);
        return newModel(client, AiCloudCallDeadline.of(Duration.ofSeconds(30)));
    }

    private VertexAiChatModel newModel(final FakeVertexAiGenerativeClient client,
                                        final AiCloudCallDeadline deadline)
    {
        final AiCloudClientScope<VertexAiGenerativeClient> scope =
                new AiCloudClientScope<>(new NeutralCloudClientFactory<>(reference -> client),
                        new CloudCredentialReference(CloudProvider.GCP, "tenant-1", "vertexai-default"));
        return new VertexAiChatModel(scope, deadline, new VertexAiRetryClassifier(), MODEL, 500);
    }
}
