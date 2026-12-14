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

package com.viveworks.appbase.ai.openai;

import com.openai.core.http.AsyncStreamResponse;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIRetryableException;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionStreamOptions;
import com.openai.models.completions.CompletionUsage;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Reactive OpenAI implementation of the provider-neutral chat contract.
 *
 * <p>The configured transport owns endpoint and credential resolution. This class retains neither
 * credential values nor raw provider failures and exposes only neutral response/error models.</p>
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class OpenAiChatModel implements ChatModel {

    private static final String PROVIDER = "openai";
    private static final int HTTP_BAD_REQUEST = 400;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_REQUEST_TIMEOUT = 408;
    private static final int HTTP_CONFLICT = 409;
    private static final int HTTP_UNPROCESSABLE_ENTITY = 422;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;
    private static final int HTTP_BAD_GATEWAY = 502;
    private static final int HTTP_SERVICE_UNAVAILABLE = 503;
    private static final int HTTP_GATEWAY_TIMEOUT = 504;

    private final OpenAiAsyncTransport transport;
    private final ChatModelCapabilities capabilities;
    private final long maxOutputTokens;

    /**
     * Creates a leaf for one configured model.
     *
     * @param transport injected official-SDK transport
     * @param model bound model identifier
     * @param maxOutputTokens positive output-token limit applied to every request
     */
    public OpenAiChatModel(final OpenAiAsyncTransport transport, final String model,
                           final long maxOutputTokens)
    {
        this.transport = java.util.Objects.requireNonNull(transport, "transport");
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
            return Mono.fromFuture(transport.complete(toParams(request, false)));
        }).map(completion -> toResponse(request, completion))
                .onErrorMap(error -> mapFailure(error));
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            requireBoundModel(request);
            final AsyncStreamResponse<ChatCompletionChunk> response =
                    transport.stream(toParams(request, true));
            return Flux.<ChatChunk>create(sink -> {
                final AtomicLong sequence = new AtomicLong();
                final AtomicReference<FinishReason> finish = new AtomicReference<>();
                final AtomicReference<TokenUsage> usage = new AtomicReference<>();
                final AtomicBoolean terminalSent = new AtomicBoolean();
                sink.onDispose(response::close);
                response.subscribe(new AsyncStreamResponse.Handler<>() {
                    @Override
                    public void onNext(final ChatCompletionChunk chunk) {
                        Mono.fromRunnable(() -> translateChunk(request, chunk, sequence, finish,
                                        usage, terminalSent, sink))
                                .onErrorResume(exception -> {
                                    response.close();
                                    sink.error(mapFailure(exception));
                                    return Mono.empty();
                                }).subscribe();
                    }

                    @Override
                    public void onComplete(final Optional<Throwable> error) {
                        if (sink.isCancelled()) {
                            return;
                        }
                        if (error.isPresent()) {
                            sink.error(mapFailure(error.orElseThrow()));
                        } else if (!terminalSent.get()) {
                            sink.error(invalidResponse());
                        } else {
                            sink.complete();
                        }
                    }
                });
            });
        }).onErrorMap(error -> mapFailure(error));
    }

    private void requireBoundModel(final ChatRequest request) {
        if (request == null) {
            throw new ChatValidationException("request must not be null");
        }
        if (!capabilities.model().equals(request.model())) {
            throw new ChatValidationException("request model does not match the configured leaf");
        }
    }

    private ChatCompletionCreateParams toParams(final ChatRequest request,
                                                 final boolean streaming)
    {
        final ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder()
                .model(capabilities.model())
                .maxCompletionTokens(maxOutputTokens);
        for (ChatMessage message : request.messages()) {
            if (message.role() == ChatRole.SYSTEM) {
                builder.addSystemMessage(message.content());
            } else if (message.role() == ChatRole.USER) {
                builder.addUserMessage(message.content());
            } else {
                builder.addAssistantMessage(message.content());
            }
        }
        if (streaming) {
            builder.streamOptions(ChatCompletionStreamOptions.builder().includeUsage(true).build());
        }
        return builder.build();
    }

    private ChatResponse toResponse(final ChatRequest request, final ChatCompletion completion) {
        final List<ChatCompletion.Choice> choices = completion.choicesOrThrow();
        if (choices.size() != 1) {
            throw invalidResponse();
        }
        final ChatCompletion.Choice choice = choices.getFirst();
        final String content = choice.messageOrThrow().content().orElseThrow(this::invalidResponse);
        return new ChatResponse(request.requestId(),
                new ChatMessage(ChatRole.ASSISTANT, content, Map.of()),
                finishReason(choice.finishReasonOrThrow().value()),
                tokenUsage(completion.usageOrThrow()), Map.of());
    }

    private void translateChunk(final ChatRequest request, final ChatCompletionChunk chunk,
                                final AtomicLong sequence,
                                final AtomicReference<FinishReason> finish,
                                final AtomicReference<TokenUsage> usage,
                                final AtomicBoolean terminalSent,
                                final reactor.core.publisher.FluxSink<ChatChunk> sink)
    {
        for (ChatCompletionChunk.Choice choice : chunk.choicesOrThrow()) {
            choice.deltaOrThrow().content().ifPresent(content -> sink.next(new ChatChunk(
                    request.requestId(), sequence.getAndIncrement(), content,
                    Optional.empty(), Optional.empty(), Map.of())));
            choice.finishReason().ifPresent(value -> finish.set(finishReason(value.value())));
        }
        chunk.usage().ifPresent(value -> usage.set(tokenUsage(value)));
        if (finish.get() != null && usage.get() != null && terminalSent.compareAndSet(false, true)) {
            sink.next(new ChatChunk(request.requestId(), sequence.getAndIncrement(), "",
                    Optional.of(finish.get()), Optional.of(usage.get()), Map.of()));
        }
    }

    private TokenUsage tokenUsage(final CompletionUsage usage) {
        final long input = usage.promptTokens().orElseThrow(this::invalidResponse);
        final long output = usage.completionTokens().orElseThrow(this::invalidResponse);
        return new TokenUsage(input, output);
    }

    private FinishReason finishReason(final ChatCompletion.Choice.FinishReason.Value value) {
        return switch (value) {
            case STOP -> FinishReason.STOP;
            case LENGTH -> FinishReason.LENGTH;
            case CONTENT_FILTER -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }

    private FinishReason finishReason(final ChatCompletionChunk.Choice.FinishReason.Value value) {
        return switch (value) {
            case STOP -> FinishReason.STOP;
            case LENGTH -> FinishReason.LENGTH;
            case CONTENT_FILTER -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }

    private RuntimeException mapFailure(final Throwable failure) {
        final Throwable cause = unwrap(failure);
        if (cause instanceof ChatProviderException exception) {
            return exception;
        }
        if (cause instanceof ChatValidationException exception) {
            return exception;
        }
        if (cause instanceof CancellationException) {
            return providerFailure(ChatErrorCode.CANCELLED, RetryDirective.nonRetryable());
        }
        if (isTimeout(cause)) {
            return providerFailure(ChatErrorCode.TIMEOUT, RetryDirective.retryableDelayUnknown());
        }
        if (cause instanceof OpenAIServiceException exception) {
            return providerFailure(statusCode(exception.statusCode()), retryDirective(exception));
        }
        if (cause instanceof OpenAIIoException || cause instanceof OpenAIRetryableException) {
            return providerFailure(ChatErrorCode.PROVIDER_UNAVAILABLE,
                    RetryDirective.retryableDelayUnknown());
        }
        if (cause instanceof com.openai.errors.OpenAIInvalidDataException ||
                cause instanceof IllegalStateException || cause instanceof ArithmeticException)
        {
            return invalidResponse();
        }
        return providerFailure(ChatErrorCode.UNKNOWN, RetryDirective.nonRetryable());
    }

    private ChatErrorCode statusCode(final int status) {
        return switch (status) {
            case HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_CONFLICT,
                    HTTP_UNPROCESSABLE_ENTITY -> ChatErrorCode.INVALID_REQUEST;
            case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHENTICATION;
            case HTTP_FORBIDDEN -> ChatErrorCode.AUTHORIZATION;
            case HTTP_REQUEST_TIMEOUT -> ChatErrorCode.TIMEOUT;
            case HTTP_TOO_MANY_REQUESTS -> ChatErrorCode.THROTTLED;
            case HTTP_INTERNAL_SERVER_ERROR, HTTP_BAD_GATEWAY, HTTP_SERVICE_UNAVAILABLE,
                    HTTP_GATEWAY_TIMEOUT -> ChatErrorCode.PROVIDER_UNAVAILABLE;
            default -> ChatErrorCode.UNKNOWN;
        };
    }

    private RetryDirective retryDirective(final OpenAIServiceException exception) {
        if (exception.statusCode() == HTTP_TOO_MANY_REQUESTS ||
                exception.statusCode() >= HTTP_INTERNAL_SERVER_ERROR)
        {
            return exception.headers()
                    .flatMap(headers -> headers.values("retry-after").stream().findFirst())
                    .flatMap(this::retryAfter)
                    .orElseGet(RetryDirective::retryableDelayUnknown);
        }
        return RetryDirective.nonRetryable();
    }

    private Optional<RetryDirective> retryAfter(final String raw) {
        try {
            final Duration delay = Duration.ofSeconds(Long.parseLong(raw.trim()));
            if (!delay.isNegative() && delay.compareTo(RetryDirective.MAX_DELAY) <= 0) {
                return Optional.of(RetryDirective.retryableAfter(delay));
            }
        } catch (NumberFormatException ignored) {
            // Invalid provider guidance is deliberately discarded.
        }
        return Optional.empty();
    }

    private boolean isTimeout(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof TimeoutException || current instanceof SocketTimeoutException ||
                    current instanceof HttpTimeoutException)
            {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private Throwable unwrap(final Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException ||
                current instanceof java.util.concurrent.ExecutionException) &&
                current.getCause() != null)
        {
            current = current.getCause();
        }
        return current;
    }

    private ChatProviderException invalidResponse() {
        return providerFailure(ChatErrorCode.INVALID_RESPONSE, RetryDirective.nonRetryable());
    }

    private ChatProviderException providerFailure(final ChatErrorCode code,
                                                   final RetryDirective retry)
    {
        return new ChatProviderException(PROVIDER, code, retry);
    }
}
