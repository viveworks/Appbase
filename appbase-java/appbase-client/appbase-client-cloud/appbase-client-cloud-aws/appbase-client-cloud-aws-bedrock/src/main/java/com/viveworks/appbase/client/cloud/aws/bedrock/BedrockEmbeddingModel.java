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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.viveworks.appbase.ai.EmbeddingCapability;
import com.viveworks.appbase.ai.EmbeddingErrorCode;
import com.viveworks.appbase.ai.EmbeddingModel;
import com.viveworks.appbase.ai.EmbeddingModelCapabilities;
import com.viveworks.appbase.ai.EmbeddingProviderException;
import com.viveworks.appbase.ai.EmbeddingRequest;
import com.viveworks.appbase.ai.EmbeddingResponse;
import com.viveworks.appbase.ai.EmbeddingValidationException;
import com.viveworks.appbase.ai.EmbeddingVector;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.ai.cloud.CloudToAiFailureTranslator;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassifier;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

/**
 * Reactive Bedrock implementation of the provider-neutral embedding contract, mapped onto Amazon
 * Titan Text Embeddings' {@code InvokeModel} wire shape -- unlike chat, Bedrock has no unified
 * cross-model embedding API the way Converse unifies chat, and Titan's own {@code InvokeModel}
 * body takes exactly one {@code inputText} per call, so a batch {@link EmbeddingRequest} issues
 * one call per input (bounded concurrency) rather than one call for the whole batch.
 *
 * <p>Smallest honest slice, disclosed rather than silently assumed: only the Titan Text
 * Embeddings family (model id containing {@code "titan-embed"}) is mapped. A leaf bound to any
 * other model id is a selected-model-without-embedding-support leaf (Plan AC: "report it
 * explicitly as unsupported") -- every {@link #embed} call on it fails with
 * {@link EmbeddingErrorCode#UNSUPPORTED_CAPABILITY} without attempting a doomed wire call. Other
 * Bedrock embedding-capable families (e.g. Cohere Embed, which uses a different request/response
 * body) are a follow-on increment, not assumed here.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BedrockEmbeddingModel implements EmbeddingModel {

    private static final String PROVIDER = "bedrock";
    private static final String TITAN_EMBED_MARKER = "titan-embed";
    private static final int MAX_CONCURRENT_CALLS = 4;
    private static final int HTTP_BAD_REQUEST = 400;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;
    private static final int HTTP_UNPROCESSABLE_ENTITY = 422;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;
    private static final int HTTP_BAD_GATEWAY = 502;
    private static final int HTTP_SERVICE_UNAVAILABLE = 503;
    private static final int HTTP_GATEWAY_TIMEOUT = 504;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AiCloudClientScope<BedrockRuntimeAsyncClient> scope;
    private final AiCloudCallDeadline deadline;
    private final CloudRetryClassifier retryClassifier;
    private final EmbeddingModelCapabilities capabilities;
    private final boolean supportsEmbedding;

    /**
     * Creates a leaf for one configured model.
     *
     * @param scope injected Cloud-to-AI client scope -- this leaf never builds its own client
     * @param deadline per-call deadline applied to every request
     * @param retryClassifier Bedrock-aware retry classification
     * @param model bound model identifier
     */
    public BedrockEmbeddingModel(final AiCloudClientScope<BedrockRuntimeAsyncClient> scope,
                                 final AiCloudCallDeadline deadline,
                                 final CloudRetryClassifier retryClassifier, final String model)
    {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.retryClassifier = Objects.requireNonNull(retryClassifier, "retryClassifier");
        this.capabilities = new EmbeddingModelCapabilities(PROVIDER, model,
                Set.of(EmbeddingCapability.VECTOR_EMBEDDING));
        this.supportsEmbedding = model != null && model.contains(TITAN_EMBED_MARKER);
    }

    @Override
    public EmbeddingModelCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public Mono<EmbeddingResponse> embed(final EmbeddingRequest request) {
        return Mono.defer(() -> {
            requireBoundModel(request);
            if (!supportsEmbedding) {
                return Mono.error(unsupported());
            }
            return Flux.range(0, request.inputs().size())
                    .flatMap(index -> embedOne(request, index), MAX_CONCURRENT_CALLS)
                    .collectList()
                    .map(results -> toEmbeddingResponse(request, results));
        });
    }

    private void requireBoundModel(final EmbeddingRequest request) {
        if (request == null) {
            throw new EmbeddingValidationException("request must not be null");
        }
        if (!capabilities.model().equals(request.model())) {
            throw new EmbeddingValidationException("request model does not match the configured leaf");
        }
    }

    private Mono<IndexedEmbedding> embedOne(final EmbeddingRequest request, final int index) {
        return deadline.apply(callInvokeModel(request.model(), request.inputs().get(index)))
                .onErrorMap(TimeoutException.class, failure -> timeoutFailure())
                .onErrorMap(CloudClientException.class, this::translateFailure)
                .map(response -> toIndexedEmbedding(index, response));
    }

    private Mono<InvokeModelResponse> callInvokeModel(final String model, final String inputText) {
        return Mono.create(sink -> {
            final CompletableFuture<InvokeModelResponse> future;
            try {
                final String body = MAPPER.createObjectNode().put("inputText", inputText).toString();
                future = scope.acquireClient().invokeModel(InvokeModelRequest.builder()
                        .modelId(model)
                        .contentType("application/json")
                        .accept("application/json")
                        .body(SdkBytes.fromUtf8String(body))
                        .build());
            } catch (RuntimeException exception) {
                sink.error(wrapCloudFailure(exception));
                return;
            }
            future.whenComplete((value, error) -> {
                if (future.isCancelled()) {
                    return;
                }
                if (error != null) {
                    sink.error(wrapCloudFailure(error));
                } else {
                    sink.success(value);
                }
            });
            sink.onCancel(() -> future.cancel(true));
        });
    }

    private IndexedEmbedding toIndexedEmbedding(final int index, final InvokeModelResponse response) {
        final JsonNode root;
        try {
            root = MAPPER.readTree(response.body().asUtf8String());
        } catch (java.io.IOException exception) {
            throw invalidResponse();
        }
        final JsonNode embedding = root.get("embedding");
        final JsonNode tokenCount = root.get("inputTextTokenCount");
        if (embedding == null || !embedding.isArray() || embedding.isEmpty() ||
                tokenCount == null || !tokenCount.isIntegralNumber())
        {
            throw invalidResponse();
        }
        final List<Float> values = toFloatList(embedding);
        return new IndexedEmbedding(new EmbeddingVector(index, values), tokenCount.longValue());
    }

    private List<Float> toFloatList(final JsonNode array) {
        final List<Float> values = new java.util.ArrayList<>();
        final int size = array.size();
        for (int i = 0; i < size; i++) {
            values.add((float) array.get(i).asDouble());
        }
        return values;
    }

    private EmbeddingResponse toEmbeddingResponse(final EmbeddingRequest request,
                                                   final List<IndexedEmbedding> results)
    {
        final List<EmbeddingVector> vectors = new java.util.ArrayList<>(results.size());
        long totalInputTokens = 0;
        final List<IndexedEmbedding> sorted = new java.util.ArrayList<>(results);
        sorted.sort(Comparator.comparingInt(result -> result.vector().inputIndex()));
        for (final IndexedEmbedding result : sorted) {
            vectors.add(result.vector());
            totalInputTokens += result.inputTokens();
        }
        return new EmbeddingResponse(request.requestId(), vectors,
                new TokenUsage(totalInputTokens, 0), Map.of());
    }

    private CloudClientException wrapCloudFailure(final Throwable cause) {
        return CloudClientException.forOperation("invokeModel", scope.reference(), unwrap(cause));
    }

    private Throwable unwrap(final Throwable failure) {
        Throwable current = failure;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private EmbeddingProviderException translateFailure(final CloudClientException failure) {
        final Throwable root = failure.getCause();
        final EmbeddingErrorCode code = errorCodeFor(root);
        final CloudRetryClassification classification = retryClassifier.classify(root);
        return new EmbeddingProviderException(PROVIDER, code,
                CloudToAiFailureTranslator.toRetryDirective(classification));
    }

    private EmbeddingErrorCode errorCodeFor(final Throwable root) {
        if (root instanceof AwsServiceException exception) {
            return statusCode(exception.statusCode());
        }
        return EmbeddingErrorCode.PROVIDER_UNAVAILABLE;
    }

    private EmbeddingErrorCode statusCode(final int status) {
        return switch (status) {
            case HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_CONFLICT,
                    HTTP_UNPROCESSABLE_ENTITY -> EmbeddingErrorCode.INVALID_REQUEST;
            case HTTP_UNAUTHORIZED -> EmbeddingErrorCode.AUTHENTICATION;
            case HTTP_FORBIDDEN -> EmbeddingErrorCode.AUTHORIZATION;
            case HTTP_TOO_MANY_REQUESTS -> EmbeddingErrorCode.THROTTLED;
            case HTTP_INTERNAL_SERVER_ERROR, HTTP_BAD_GATEWAY, HTTP_SERVICE_UNAVAILABLE,
                    HTTP_GATEWAY_TIMEOUT -> EmbeddingErrorCode.PROVIDER_UNAVAILABLE;
            default -> EmbeddingErrorCode.UNKNOWN;
        };
    }

    private EmbeddingProviderException timeoutFailure() {
        return new EmbeddingProviderException(PROVIDER, EmbeddingErrorCode.TIMEOUT,
                RetryDirective.retryableDelayUnknown());
    }

    private EmbeddingProviderException invalidResponse() {
        return new EmbeddingProviderException(PROVIDER, EmbeddingErrorCode.INVALID_RESPONSE,
                RetryDirective.nonRetryable());
    }

    private EmbeddingProviderException unsupported() {
        return new EmbeddingProviderException(PROVIDER, EmbeddingErrorCode.UNSUPPORTED_CAPABILITY,
                RetryDirective.nonRetryable());
    }

    private record IndexedEmbedding(EmbeddingVector vector, long inputTokens) {
    }
}
