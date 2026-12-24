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

package com.viveworks.appbase.client.cloud.aws.bedrock;

import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.client.NeutralCloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.TokenUsage;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * This leaf's own fixture-based test -- not the shared {@code ProviderLeafConformance} kit,
 * because that kit's throttled fixture asserts a specific 3-second retry-after delay this leaf
 * deliberately does not extract (see {@link BedrockRetryClassifier}'s javadoc: no documented
 * Bedrock retry-after value exists to extract, so THROTTLED always reports
 * {@code retryableDelayUnknown}). Covers {@code complete()} end to end: success, malformed
 * response, a representative provider-failure status mapping, timeout, and cancellation reaching
 * the transport.
 *
 * <p><b>Disclosed gap:</b> {@code stream()}'s successful content-delta dispatch path (the
 * {@code ConverseStreamResponseHandler.Visitor} wiring in {@link BedrockChatModel}) is exercised
 * by code review and compilation only this increment, not by an executed test -- simulating AWS
 * SDK v2's internal event-stream dispatch from a hand-built fixture without the ability to
 * compile first was judged too risky to guess at blind. {@code stream()}'s failure-mapping and
 * cancellation paths, which do not depend on that dispatch machinery, are covered below.
 */
class BedrockChatModelTest {

    private static final String MODEL = "amazon.nova-lite-v1:0";
    private static final ChatRequest REQUEST = new ChatRequest("req-1", MODEL,
            List.of(new ChatMessage(ChatRole.SYSTEM, "be terse", Map.of()),
                    new ChatMessage(ChatRole.USER, "hello", Map.of())),
            Map.of());

    @Test
    void completeMapsASuccessfulConverseResponse() {
        final BedrockChatModel model = modelForConverse(request -> CompletableFuture.completedFuture(
                ConverseResponse.builder()
                        .output(ConverseOutput.builder()
                                .message(Message.builder()
                                        .content(ContentBlock.fromText("hi there"))
                                        .build())
                                .build())
                        .stopReason(StopReason.END_TURN)
                        .usage(TokenUsage.builder().inputTokens(3).outputTokens(2).build())
                        .build()));

        StepVerifier.create(model.complete(REQUEST))
                .expectNextMatches(response -> response.message().content().equals("hi there") &&
                        response.message().role() == ChatRole.ASSISTANT &&
                        response.finishReason() == FinishReason.STOP &&
                        response.usage().inputTokens() == 3 && response.usage().outputTokens() == 2)
                .verifyComplete();
    }

    @Test
    void completeReportsInvalidResponseForMalformedOutput() {
        final BedrockChatModel model = modelForConverse(request -> CompletableFuture.completedFuture(
                ConverseResponse.builder()
                        .output(ConverseOutput.builder()
                                .message(Message.builder().content(List.of()).build())
                                .build())
                        .stopReason(StopReason.END_TURN)
                        .usage(TokenUsage.builder().inputTokens(1).outputTokens(0).build())
                        .build()));

        verifyFailure(model.complete(REQUEST), ChatErrorCode.INVALID_RESPONSE, false);
    }

    @Test
    void completeMapsAnAuthorizationFailure() {
        final BedrockChatModel model = modelForConverse(request -> {
            final CompletableFuture<ConverseResponse> future = new CompletableFuture<>();
            future.completeExceptionally(AwsServiceException.builder()
                    .statusCode(403).message("access denied").build());
            return future;
        });

        verifyFailure(model.complete(REQUEST), ChatErrorCode.AUTHORIZATION, false);
    }

    @Test
    void completeMapsAThrottledFailureAsRetryable() {
        final BedrockChatModel model = modelForConverse(request -> {
            final CompletableFuture<ConverseResponse> future = new CompletableFuture<>();
            future.completeExceptionally(AwsServiceException.builder()
                    .statusCode(429).message("throttled").build());
            return future;
        });

        verifyFailure(model.complete(REQUEST), ChatErrorCode.THROTTLED, true);
    }

    @Test
    void completeTimesOutWhenTheDeadlineElapses() {
        final BedrockChatModel model = modelForConverse(
                AiCloudCallDeadline.of(Duration.ofMillis(20)),
                request -> new CompletableFuture<>());

        verifyFailure(model.complete(REQUEST), ChatErrorCode.TIMEOUT, true);
    }

    @Test
    void completeCancellationReachesTheTransport() {
        final AtomicReference<CompletableFuture<ConverseResponse>> captured = new AtomicReference<>();
        final BedrockChatModel model = modelForConverse(request -> {
            final CompletableFuture<ConverseResponse> future = new CompletableFuture<>();
            captured.set(future);
            return future;
        });

        StepVerifier.create(model.complete(REQUEST)).thenCancel().verify();
        Assertions.assertTrue(captured.get().isCancelled(),
                "completion cancellation must reach the provider transport");
    }

    @Test
    void streamMapsAProviderFailure() {
        final BedrockChatModel model = modelForConverseStream((request, handler) -> {
            final CompletableFuture<Void> future = new CompletableFuture<>();
            future.completeExceptionally(AwsServiceException.builder()
                    .statusCode(500).message("internal error").build());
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
    void streamCancellationReachesTheTransport() {
        final AtomicReference<CompletableFuture<Void>> captured = new AtomicReference<>();
        final BedrockChatModel model = modelForConverseStream((request, handler) -> {
            final CompletableFuture<Void> future = new CompletableFuture<>();
            captured.set(future);
            return future;
        });

        StepVerifier.create(model.stream(REQUEST), 0).thenCancel().verify();
        Assertions.assertTrue(captured.get().isCancelled(),
                "stream cancellation must close the provider transport");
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

    private BedrockChatModel modelForConverse(
            final java.util.function.Function<software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest,
                    CompletableFuture<ConverseResponse>> onConverse)
    {
        return modelForConverse(AiCloudCallDeadline.of(Duration.ofSeconds(30)), onConverse);
    }

    private BedrockChatModel modelForConverse(final AiCloudCallDeadline deadline,
            final java.util.function.Function<software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest,
                    CompletableFuture<ConverseResponse>> onConverse)
    {
        final FakeBedrockRuntimeAsyncClient client = FakeBedrockRuntimeAsyncClient.forConverse(onConverse);
        return newModel(client, deadline);
    }

    private BedrockChatModel modelForConverseStream(
            final java.util.function.BiFunction<
                    software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamRequest,
                    software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamResponseHandler,
                    CompletableFuture<Void>> onConverseStream)
    {
        final FakeBedrockRuntimeAsyncClient client =
                FakeBedrockRuntimeAsyncClient.forConverseStream(onConverseStream);
        return newModel(client, AiCloudCallDeadline.of(Duration.ofSeconds(30)));
    }

    private BedrockChatModel newModel(final FakeBedrockRuntimeAsyncClient client,
                                      final AiCloudCallDeadline deadline)
    {
        final AiCloudClientScope<software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient> scope =
                new AiCloudClientScope<>(new NeutralCloudClientFactory<>(reference -> client),
                        new CloudCredentialReference(CloudProvider.AWS, "tenant-1", "bedrock-default"));
        return new BedrockChatModel(scope, deadline, new BedrockRetryClassifier(), MODEL, 500);
    }
}
