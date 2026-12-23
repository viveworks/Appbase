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

import com.viveworks.appbase.ai.EmbeddingErrorCode;
import com.viveworks.appbase.ai.EmbeddingProviderException;
import com.viveworks.appbase.ai.EmbeddingRequest;
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.client.NeutralCloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** This leaf's own fixture-based test, same rationale as {@link BedrockChatModelTest}. */
class BedrockEmbeddingModelTest {

    private static final String TITAN_MODEL = "amazon.titan-embed-text-v2:0";
    private static final String UNSUPPORTED_MODEL = "amazon.nova-lite-v1:0";

    @Test
    void embedMapsASuccessfulBatchInOriginalOrderAndSumsUsage() {
        final AtomicInteger calls = new AtomicInteger();
        final BedrockEmbeddingModel model = modelForInvoke(TITAN_MODEL, request -> {
            final int ordinal = calls.getAndIncrement();
            final String body = ordinal == 0
                    ? "{\"embedding\":[0.1,0.2],\"inputTextTokenCount\":4}"
                    : "{\"embedding\":[0.3,0.4],\"inputTextTokenCount\":5}";
            return CompletableFuture.completedFuture(InvokeModelResponse.builder()
                    .body(SdkBytes.fromUtf8String(body)).build());
        });
        final EmbeddingRequest request = new EmbeddingRequest("req-1", TITAN_MODEL,
                List.of("first", "second"), Map.of());

        StepVerifier.create(model.embed(request)).expectNextMatches(response ->
                response.embeddings().size() == 2 &&
                        response.embeddings().get(0).inputIndex() == 0 &&
                        response.embeddings().get(1).inputIndex() == 1 &&
                        response.usage().inputTokens() == 9 &&
                        response.usage().outputTokens() == 0
        ).verifyComplete();
    }

    @Test
    void embedReportsUnsupportedCapabilityForANonEmbeddingModelWithoutCallingTheTransport() {
        final BedrockEmbeddingModel model = modelForInvoke(UNSUPPORTED_MODEL, request -> {
            throw new AssertionError("must not call the transport for an unsupported model");
        });
        final EmbeddingRequest request = new EmbeddingRequest("req-1", UNSUPPORTED_MODEL,
                List.of("text"), Map.of());

        StepVerifier.create(model.embed(request)).expectErrorSatisfies(error -> {
            final EmbeddingProviderException failure = Assertions.assertInstanceOf(
                    EmbeddingProviderException.class, error);
            Assertions.assertEquals(EmbeddingErrorCode.UNSUPPORTED_CAPABILITY, failure.errorCode());
        }).verify();
    }

    @Test
    void embedMapsAProviderFailure() {
        final BedrockEmbeddingModel model = modelForInvoke(TITAN_MODEL, request -> {
            final CompletableFuture<InvokeModelResponse> future = new CompletableFuture<>();
            future.completeExceptionally(AwsServiceException.builder()
                    .statusCode(400).message("bad request").build());
            return future;
        });
        final EmbeddingRequest request = new EmbeddingRequest("req-1", TITAN_MODEL,
                List.of("text"), Map.of());

        StepVerifier.create(model.embed(request)).expectErrorSatisfies(error -> {
            final EmbeddingProviderException failure = Assertions.assertInstanceOf(
                    EmbeddingProviderException.class, error);
            Assertions.assertEquals(EmbeddingErrorCode.INVALID_REQUEST, failure.errorCode());
            Assertions.assertFalse(failure.retryable());
        }).verify();
    }

    @Test
    void embedReportsInvalidResponseForMalformedJson() {
        final BedrockEmbeddingModel model = modelForInvoke(TITAN_MODEL, request ->
                CompletableFuture.completedFuture(InvokeModelResponse.builder()
                        .body(SdkBytes.fromUtf8String("{\"notEmbedding\":true}")).build()));
        final EmbeddingRequest request = new EmbeddingRequest("req-1", TITAN_MODEL,
                List.of("text"), Map.of());

        StepVerifier.create(model.embed(request)).expectErrorSatisfies(error -> {
            final EmbeddingProviderException failure = Assertions.assertInstanceOf(
                    EmbeddingProviderException.class, error);
            Assertions.assertEquals(EmbeddingErrorCode.INVALID_RESPONSE, failure.errorCode());
        }).verify();
    }

    @Test
    void embedTimesOutWhenTheDeadlineElapses() {
        final BedrockEmbeddingModel model = modelForInvoke(TITAN_MODEL,
                AiCloudCallDeadline.of(Duration.ofMillis(20)), request -> new CompletableFuture<>());
        final EmbeddingRequest request = new EmbeddingRequest("req-1", TITAN_MODEL,
                List.of("text"), Map.of());

        StepVerifier.create(model.embed(request)).expectErrorSatisfies(error -> {
            final EmbeddingProviderException failure = Assertions.assertInstanceOf(
                    EmbeddingProviderException.class, error);
            Assertions.assertEquals(EmbeddingErrorCode.TIMEOUT, failure.errorCode());
        }).verify();
    }

    private BedrockEmbeddingModel modelForInvoke(final String model,
            final java.util.function.Function<InvokeModelRequest,
                    CompletableFuture<InvokeModelResponse>> onInvokeModel)
    {
        return modelForInvoke(model, AiCloudCallDeadline.of(Duration.ofSeconds(30)), onInvokeModel);
    }

    private BedrockEmbeddingModel modelForInvoke(final String model, final AiCloudCallDeadline deadline,
            final java.util.function.Function<InvokeModelRequest,
                    CompletableFuture<InvokeModelResponse>> onInvokeModel)
    {
        final FakeBedrockRuntimeAsyncClient client = FakeBedrockRuntimeAsyncClient.forInvokeModel(onInvokeModel);
        final AiCloudClientScope<BedrockRuntimeAsyncClient> scope = new AiCloudClientScope<>(
                new NeutralCloudClientFactory<>(reference -> client),
                new CloudCredentialReference(CloudProvider.AWS, "tenant-1", "bedrock-default"));
        return new BedrockEmbeddingModel(scope, deadline, new BedrockRetryClassifier(), model);
    }
}
