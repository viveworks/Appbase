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

import com.google.genai.ResponseStream;
import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;
import com.google.genai.types.GenerateContentResponse;
import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.FinishReason;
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
import reactor.core.scheduler.Schedulers;

import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reactive Vertex AI (Gemini) implementation of the provider-neutral chat contract, using the
 * Google Gen AI SDK's {@code generateContent}/{@code generateContentStream} API. Composed
 * entirely around the N01 Cloud-to-AI boundary -- {@link AiCloudClientScope} for client
 * acquisition, {@link AiCloudCallDeadline} for the per-call timeout/cancellation, and
 * {@link CloudToAiFailureTranslator} for the final neutral-exception assembly -- and never
 * discovers credentials or constructs a raw {@code com.google.genai.Client} itself.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class VertexAiChatModel implements ChatModel {

    private static final String PROVIDER = "vertexai";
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

    private final AiCloudClientScope<VertexAiGenerativeClient> scope;
    private final AiCloudCallDeadline deadline;
    private final CloudRetryClassifier retryClassifier;
    private final ChatModelCapabilities capabilities;
    private final int maxOutputTokens;

    /**
     * Creates a leaf for one configured model.
     *
     * @param scope injected Cloud-to-AI client scope -- this leaf never builds its own client
     * @param deadline per-call deadline applied to every request
     * @param retryClassifier Vertex AI-aware retry classification
     * @param model bound model identifier
     * @param maxOutputTokens positive output-token limit applied to every request
     */
    public VertexAiChatModel(final AiCloudClientScope<VertexAiGenerativeClient> scope,
                             final AiCloudCallDeadline deadline,
                             final CloudRetryClassifier retryClassifier,
                             final String model, final int maxOutputTokens)
    {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.retryClassifier = Objects.requireNonNull(retryClassifier, "retryClassifier");
        this.capabilities = new ChatModelCapabilities(PROVIDER, model,
                Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING,
                        ChatCapability.SYSTEM_MESSAGES));
        if (maxOutputTokens <= 0) {
            throw new ChatValidationException("maxOutputTokens must be positive");
        }
        this.maxOutputTokens = maxOutputTokens;
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        return Mono.defer(() -> {
            requireBoundModel(request);
            return deadline.apply(callGenerateContent(request))
                    .onErrorMap(TimeoutException.class, failure -> timeoutFailure())
                    .onErrorMap(CloudClientException.class, this::translateFailure)
                    .map(response -> toChatResponse(request, response));
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            requireBoundModel(request);
            return deadline.apply(callGenerateContentStream(request))
                    .onErrorMap(TimeoutException.class, failure -> timeoutFailure())
                    .onErrorMap(CloudClientException.class, this::translateFailure);
        });
    }

    private void requireBoundModel(final ChatRequest request) {
        if (request == null) {
            throw new ChatValidationException("request must not be null");
        }
        if (!capabilities.model().equals(request.model())) {
            throw new ChatValidationException("request model does not match the configured leaf");
        }
    }

    private Mono<GenerateContentResponse> callGenerateContent(final ChatRequest request) {
        return Mono.<GenerateContentResponse>create(sink -> {
            final CompletableFuture<GenerateContentResponse> future = scope.acquireClient().generateContent(
                    capabilities.model(), VertexAiWireMapper.toContents(request),
                    VertexAiWireMapper.toConfig(request, maxOutputTokens));
            future.whenComplete((value, error) -> {
                if (future.isCancelled()) {
                    return;
                }
                if (error != null) {
                    sink.error(wrapCloudFailure("generateContent", error));
                } else {
                    sink.success(value);
                }
            });
            sink.onCancel(() -> future.cancel(true));
        }).onErrorMap(failure -> !(failure instanceof CloudClientException),
                failure -> wrapCloudFailure("generateContent", failure));
    }

    private Flux<ChatChunk> callGenerateContentStream(final ChatRequest request) {
        return Mono.<ResponseStream<GenerateContentResponse>>create(sink -> {
            final CompletableFuture<ResponseStream<GenerateContentResponse>> future =
                    scope.acquireClient().generateContentStream(
                            capabilities.model(), VertexAiWireMapper.toContents(request),
                            VertexAiWireMapper.toConfig(request, maxOutputTokens));
            future.whenComplete((value, error) -> {
                if (future.isCancelled()) {
                    return;
                }
                if (error != null) {
                    sink.error(wrapCloudFailure("generateContentStream", error));
                } else {
                    sink.success(value);
                }
            });
            sink.onCancel(() -> future.cancel(true));
        }).onErrorMap(failure -> !(failure instanceof CloudClientException),
                failure -> wrapCloudFailure("generateContentStream", failure))
          .flatMapMany(stream -> toChunkFlux(request, stream));
    }

    /**
     * Bridges the SDK's blocking {@link ResponseStream} iterator onto a backpressure-aware
     * {@link Flux}, off the Reactor event-loop thread ({@link Schedulers#boundedElastic()}: the
     * iterator's {@code hasNext()}/{@code next()} block on network I/O, undocumented by the SDK
     * itself but assumed by construction -- see this module's README). {@code sink.onDispose}
     * guarantees {@link ResponseStream#close()} runs exactly once on every termination path
     * (success, failure, or downstream cancellation) -- the only cancellation hook this SDK
     * documents.
     */
    private Flux<ChatChunk> toChunkFlux(final ChatRequest request,
                                         final ResponseStream<GenerateContentResponse> stream)
    {
        return Flux.<ChatChunk>create(sink -> {
            sink.onDispose(stream::close);
            final AtomicLong sequence = new AtomicLong();
            boolean terminal = false;
            final Iterator<GenerateContentResponse> iterator = stream.iterator();
            while (!sink.isCancelled() && iterator.hasNext()) {
                final GenerateContentResponse response = iterator.next();
                final Optional<FinishReason> finishReason = VertexAiWireMapper.toFinishReason(response);
                final String text = response.text();
                if (finishReason.isPresent()) {
                    final TokenUsage usage = VertexAiWireMapper.toUsage(response);
                    if (usage == null) {
                        sink.error(invalidResponse());
                        return;
                    }
                    sink.next(new ChatChunk(request.requestId(), sequence.getAndIncrement(),
                            text == null ? "" : text, finishReason, Optional.of(usage), Map.of()));
                    terminal = true;
                    break;
                }
                if (text != null && !text.isEmpty()) {
                    sink.next(new ChatChunk(request.requestId(), sequence.getAndIncrement(), text,
                            Optional.empty(), Optional.empty(), Map.of()));
                }
            }
            if (sink.isCancelled()) {
                return;
            }
            if (terminal) {
                sink.complete();
            } else {
                sink.error(invalidResponse());
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private ChatResponse toChatResponse(final ChatRequest request, final GenerateContentResponse response) {
        final String text = response.text();
        if (text == null || text.isEmpty()) {
            throw invalidResponse();
        }
        final Optional<FinishReason> finishReason = VertexAiWireMapper.toFinishReason(response);
        final TokenUsage usage = VertexAiWireMapper.toUsage(response);
        if (finishReason.isEmpty() || usage == null) {
            throw invalidResponse();
        }
        return new ChatResponse(request.requestId(),
                new ChatMessage(ChatRole.ASSISTANT, text, Map.of()), finishReason.get(), usage, Map.of());
    }

    private CloudClientException wrapCloudFailure(final String operation, final Throwable cause) {
        return CloudClientException.forOperation(operation, scope.reference(), unwrap(cause));
    }

    private Throwable unwrap(final Throwable failure) {
        Throwable current = failure;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private ChatProviderException translateFailure(final CloudClientException failure) {
        final Throwable root = failure.getCause();
        final ChatErrorCode code = errorCodeFor(root);
        final CloudRetryClassification classification = retryClassifier.classify(root);
        return CloudToAiFailureTranslator.toProviderException(PROVIDER, code, classification);
    }

    private ChatErrorCode errorCodeFor(final Throwable root) {
        if (root instanceof CancellationException) {
            return ChatErrorCode.CANCELLED;
        }
        if (root instanceof ApiException exception) {
            return statusCode(exception.code());
        }
        if (root instanceof GenAiIOException) {
            return ChatErrorCode.PROVIDER_UNAVAILABLE;
        }
        return ChatErrorCode.PROVIDER_UNAVAILABLE;
    }

    private ChatErrorCode statusCode(final int status) {
        return switch (status) {
            case HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_CONFLICT,
                    HTTP_UNPROCESSABLE_ENTITY -> ChatErrorCode.INVALID_REQUEST;
            case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHENTICATION;
            case HTTP_FORBIDDEN -> ChatErrorCode.AUTHORIZATION;
            case HTTP_TOO_MANY_REQUESTS -> ChatErrorCode.THROTTLED;
            case HTTP_INTERNAL_SERVER_ERROR, HTTP_BAD_GATEWAY, HTTP_SERVICE_UNAVAILABLE,
                    HTTP_GATEWAY_TIMEOUT -> ChatErrorCode.PROVIDER_UNAVAILABLE;
            default -> ChatErrorCode.UNKNOWN;
        };
    }

    private ChatProviderException timeoutFailure() {
        return new ChatProviderException(PROVIDER, ChatErrorCode.TIMEOUT,
                RetryDirective.retryableDelayUnknown());
    }

    private ChatProviderException invalidResponse() {
        return new ChatProviderException(PROVIDER, ChatErrorCode.INVALID_RESPONSE,
                RetryDirective.nonRetryable());
    }
}
