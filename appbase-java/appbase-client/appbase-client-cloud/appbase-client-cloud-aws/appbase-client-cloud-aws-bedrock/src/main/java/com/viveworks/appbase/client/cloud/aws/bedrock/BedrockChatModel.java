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
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamResponseHandler;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Reactive Bedrock implementation of the provider-neutral chat contract, using the unified
 * Converse/ConverseStream API (not the older, per-model-family {@code InvokeModel} JSON path) so
 * one leaf works across every Converse-supporting Bedrock model (Plan N02 AC: provider/model-
 * neutral mapping). Composed entirely around the N01 Cloud-to-AI boundary -- {@link AiCloudClientScope}
 * for client acquisition, {@link AiCloudCallDeadline} for the per-call timeout/cancellation, and
 * {@link CloudToAiFailureTranslator} for the final neutral-exception assembly -- and never
 * discovers credentials or constructs a raw {@link BedrockRuntimeAsyncClient} itself (EA
 * architecture ruling, 2026-12-23T22:18:39Z).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BedrockChatModel implements ChatModel {

    private static final String PROVIDER = "bedrock";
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

    private final AiCloudClientScope<BedrockRuntimeAsyncClient> scope;
    private final AiCloudCallDeadline deadline;
    private final CloudRetryClassifier retryClassifier;
    private final ChatModelCapabilities capabilities;
    private final int maxOutputTokens;

    /**
     * Creates a leaf for one configured model.
     *
     * @param scope injected Cloud-to-AI client scope -- this leaf never builds its own client
     * @param deadline per-call deadline applied to every request
     * @param retryClassifier Bedrock-aware retry classification
     * @param model bound model identifier
     * @param maxOutputTokens positive output-token limit applied to every request
     */
    public BedrockChatModel(final AiCloudClientScope<BedrockRuntimeAsyncClient> scope,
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
            return deadline.apply(callConverse(request))
                    .onErrorMap(TimeoutException.class, failure -> timeoutFailure())
                    .onErrorMap(CloudClientException.class, this::translateFailure)
                    .map(response -> toChatResponse(request, response));
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            requireBoundModel(request);
            return deadline.apply(callConverseStream(request))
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

    private Mono<ConverseResponse> callConverse(final ChatRequest request) {
        return Mono.create(sink -> {
            final CompletableFuture<ConverseResponse> future;
            try {
                future = scope.acquireClient().converse(
                        BedrockWireMapper.toConverseRequest(request, maxOutputTokens));
            } catch (RuntimeException exception) {
                sink.error(wrapCloudFailure("converse", exception));
                return;
            }
            future.whenComplete((value, error) -> {
                if (future.isCancelled()) {
                    return;
                }
                if (error != null) {
                    sink.error(wrapCloudFailure("converse", error));
                } else {
                    sink.success(value);
                }
            });
            sink.onCancel(() -> future.cancel(true));
        });
    }

    private Flux<ChatChunk> callConverseStream(final ChatRequest request) {
        return Flux.create(sink -> {
            final AtomicLong sequence = new AtomicLong();
            final AtomicReference<FinishReason> finish = new AtomicReference<>();
            final AtomicReference<TokenUsage> usage = new AtomicReference<>();
            final AtomicBoolean terminal = new AtomicBoolean();
            final CompletableFuture<Void> future;
            try {
                future = scope.acquireClient().converseStream(
                        BedrockWireMapper.toConverseStreamRequest(request, maxOutputTokens),
                        ConverseStreamResponseHandler.builder()
                                .subscriber(ConverseStreamResponseHandler.Visitor.builder()
                                        .onContentBlockDelta(event -> {
                                            final String text = event.delta() == null ? null :
                                                    event.delta().text();
                                            if (text != null && !text.isEmpty()) {
                                                sink.next(new ChatChunk(request.requestId(),
                                                        sequence.getAndIncrement(), text,
                                                        Optional.empty(), Optional.empty(), Map.of()));
                                            }
                                        })
                                        .onMessageStop(event -> finish.set(
                                                BedrockWireMapper.toFinishReason(event.stopReason())))
                                        .onMetadata(event -> usage.set(
                                                BedrockWireMapper.toUsage(event.usage())))
                                        .build())
                                .onError(error -> {
                                    if (terminal.compareAndSet(false, true)) {
                                        sink.error(wrapCloudFailure("converseStream", error));
                                    }
                                })
                                .build());
            } catch (RuntimeException exception) {
                sink.error(wrapCloudFailure("converseStream", exception));
                return;
            }
            sink.onDispose(() -> future.cancel(true));
            future.whenComplete((value, error) -> {
                if (sink.isCancelled() || !terminal.compareAndSet(false, true)) {
                    return;
                }
                if (error != null) {
                    sink.error(wrapCloudFailure("converseStream", error));
                    return;
                }
                final FinishReason finishReason = finish.get();
                final TokenUsage tokenUsage = usage.get();
                if (finishReason == null || tokenUsage == null) {
                    sink.error(invalidResponse());
                } else {
                    sink.next(new ChatChunk(request.requestId(), sequence.getAndIncrement(), "",
                            Optional.of(finishReason), Optional.of(tokenUsage), Map.of()));
                    sink.complete();
                }
            });
        });
    }

    private ChatResponse toChatResponse(final ChatRequest request, final ConverseResponse response) {
        if (response.output() == null || response.output().message() == null ||
                response.output().message().content() == null ||
                response.output().message().content().isEmpty() ||
                response.output().message().content().get(0).text() == null)
        {
            throw invalidResponse();
        }
        final String text = response.output().message().content().get(0).text();
        final FinishReason finishReason = BedrockWireMapper.toFinishReason(response.stopReason());
        final TokenUsage usage = BedrockWireMapper.toUsage(response.usage());
        if (usage == null) {
            throw invalidResponse();
        }
        return new ChatResponse(request.requestId(),
                new ChatMessage(ChatRole.ASSISTANT, text, Map.of()), finishReason, usage, Map.of());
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
        if (root instanceof AwsServiceException exception) {
            return statusCode(exception.statusCode());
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
