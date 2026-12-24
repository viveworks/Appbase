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

import com.openai.core.http.AsyncStreamResponse;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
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

import java.util.List;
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

/**
 * Reactive Azure OpenAI implementation of the provider-neutral chat contract, using the OpenAI
 * Java SDK's chat-completions API pointed at an Azure OpenAI deployment's v1-compatible endpoint.
 * Composed entirely around the N01 Cloud-to-AI boundary -- {@link AiCloudClientScope} for client
 * acquisition, {@link AiCloudCallDeadline} for the per-call timeout/cancellation, and
 * {@link CloudToAiFailureTranslator} for the final neutral-exception assembly -- and never
 * discovers credentials or constructs a raw provider client itself.
 *
 * <p>Unlike the GCP Vertex AI leaf, this SDK's streaming API hands back its stream handle
 * synchronously and delivers chunks through callbacks rather than a blocking iterator, so
 * {@link #callCreateChatCompletionStreaming(ChatRequest)} is a plain callback-driven
 * {@link Flux#create}, with no need for a dedicated scheduler.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AzureOpenAiChatModel implements ChatModel {

    private static final String PROVIDER = "azure-openai";
    private static final int HTTP_BAD_REQUEST = 400;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_UNPROCESSABLE_ENTITY = 422;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;

    private final AiCloudClientScope<AzureOpenAiChatClient> scope;
    private final AiCloudCallDeadline deadline;
    private final CloudRetryClassifier retryClassifier;
    private final ChatModelCapabilities capabilities;
    private final int maxCompletionTokens;

    /**
     * Creates a leaf for one configured model.
     *
     * @param scope injected Cloud-to-AI client scope -- this leaf never builds its own client
     * @param deadline per-call deadline applied to every request
     * @param retryClassifier Azure OpenAI-aware retry classification
     * @param model bound model/deployment identifier
     * @param maxCompletionTokens positive output-token limit applied to every request
     */
    public AzureOpenAiChatModel(final AiCloudClientScope<AzureOpenAiChatClient> scope,
                                final AiCloudCallDeadline deadline,
                                final CloudRetryClassifier retryClassifier,
                                final String model, final int maxCompletionTokens)
    {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.deadline = Objects.requireNonNull(deadline, "deadline");
        this.retryClassifier = Objects.requireNonNull(retryClassifier, "retryClassifier");
        this.capabilities = new ChatModelCapabilities(PROVIDER, model,
                Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING,
                        ChatCapability.SYSTEM_MESSAGES));
        if (maxCompletionTokens <= 0) {
            throw new ChatValidationException("maxCompletionTokens must be positive");
        }
        this.maxCompletionTokens = maxCompletionTokens;
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        return Mono.defer(() -> {
            requireBoundModel(request);
            return deadline.apply(callCreateChatCompletion(request))
                    .onErrorMap(TimeoutException.class, failure -> timeoutFailure())
                    .onErrorMap(CloudClientException.class, this::translateFailure)
                    .map(response -> toChatResponse(request, response));
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            requireBoundModel(request);
            return deadline.apply(callCreateChatCompletionStreaming(request))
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

    private Mono<ChatCompletion> callCreateChatCompletion(final ChatRequest request) {
        final ChatCompletionCreateParams params =
                AzureOpenAiWireMapper.toParams(request, capabilities.model(), maxCompletionTokens);
        return Mono.<ChatCompletion>create(sink -> {
            final CompletableFuture<ChatCompletion> future = scope.acquireClient().createChatCompletion(params);
            future.whenComplete((value, error) -> {
                if (future.isCancelled()) {
                    return;
                }
                if (error != null) {
                    sink.error(wrapCloudFailure("createChatCompletion", error));
                } else {
                    sink.success(value);
                }
            });
            sink.onCancel(() -> future.cancel(true));
        }).onErrorMap(failure -> !(failure instanceof CloudClientException),
                failure -> wrapCloudFailure("createChatCompletion", failure));
    }

    /**
     * Bridges this SDK's callback-driven {@link AsyncStreamResponse} onto a {@link Flux}. The
     * stream handle itself is acquired synchronously (a synchronous failure here, e.g. request
     * validation, is caught by {@link Flux#create}'s own generator-exception handling); chunk
     * delivery after that is entirely callback-driven, so no blocking bridge or dedicated
     * scheduler is needed. {@code sink.onDispose} guarantees the stream closes exactly once on
     * every termination path (success, failure, or downstream cancellation).
     */
    private Flux<ChatChunk> callCreateChatCompletionStreaming(final ChatRequest request) {
        final ChatCompletionCreateParams params =
                AzureOpenAiWireMapper.toParams(request, capabilities.model(), maxCompletionTokens);
        return Flux.<ChatChunk>create(sink -> {
            final AsyncStreamResponse<ChatCompletionChunk> response =
                    scope.acquireClient().createChatCompletionStreaming(params);
            sink.onDispose(response::close);
            final AtomicLong sequence = new AtomicLong();
            final AtomicBoolean terminal = new AtomicBoolean();
            response.subscribe(new AsyncStreamResponse.Handler<ChatCompletionChunk>() {
                @Override
                public void onNext(final ChatCompletionChunk chunk) {
                    if (terminal.get()) {
                        return;
                    }
                    final List<ChatCompletionChunk.Choice> choices = chunk.choices().orElse(List.of());
                    if (choices.isEmpty()) {
                        return;
                    }
                    final ChatCompletionChunk.Choice choice = choices.get(0);
                    final String text = AzureOpenAiWireMapper.toDeltaText(choice);
                    final Optional<FinishReason> finishReason = AzureOpenAiWireMapper.toFinishReason(choice);
                    if (finishReason.isPresent()) {
                        terminal.set(true);
                        sink.next(new ChatChunk(request.requestId(), sequence.getAndIncrement(),
                                text == null ? "" : text, finishReason, Optional.empty(), Map.of()));
                        sink.complete();
                        return;
                    }
                    if (text != null && !text.isEmpty()) {
                        sink.next(new ChatChunk(request.requestId(), sequence.getAndIncrement(), text,
                                Optional.empty(), Optional.empty(), Map.of()));
                    }
                }

                @Override
                public void onComplete(final Optional<Throwable> error) {
                    if (terminal.get()) {
                        return;
                    }
                    if (error.isPresent()) {
                        sink.error(wrapCloudFailure("createChatCompletionStreaming", error.get()));
                    } else {
                        sink.error(invalidResponse());
                    }
                }
            });
        }).onErrorMap(failure -> !(failure instanceof CloudClientException) && !(failure instanceof ChatProviderException),
                failure -> wrapCloudFailure("createChatCompletionStreaming", failure));
    }

    private ChatResponse toChatResponse(final ChatRequest request, final ChatCompletion response) {
        final String text = AzureOpenAiWireMapper.toContent(response);
        if (text == null || text.isEmpty()) {
            throw invalidResponse();
        }
        final Optional<FinishReason> finishReason = AzureOpenAiWireMapper.toFinishReason(response);
        if (finishReason.isEmpty()) {
            throw invalidResponse();
        }
        final TokenUsage usage = AzureOpenAiWireMapper.toUsage(response);
        if (usage == null) {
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
        if (root instanceof OpenAIServiceException exception) {
            return statusCode(exception.statusCode());
        }
        if (root instanceof OpenAIIoException) {
            return ChatErrorCode.PROVIDER_UNAVAILABLE;
        }
        return ChatErrorCode.PROVIDER_UNAVAILABLE;
    }

    private ChatErrorCode statusCode(final int status) {
        return switch (status) {
            case HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_UNPROCESSABLE_ENTITY -> ChatErrorCode.INVALID_REQUEST;
            case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHENTICATION;
            case HTTP_FORBIDDEN -> ChatErrorCode.AUTHORIZATION;
            case HTTP_TOO_MANY_REQUESTS -> ChatErrorCode.THROTTLED;
            default -> status >= HTTP_INTERNAL_SERVER_ERROR ?
                    ChatErrorCode.PROVIDER_UNAVAILABLE : ChatErrorCode.UNKNOWN;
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
