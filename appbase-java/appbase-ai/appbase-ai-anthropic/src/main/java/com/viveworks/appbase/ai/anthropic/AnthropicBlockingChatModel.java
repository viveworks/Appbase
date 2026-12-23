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

import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicRetryableException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.blocking.BlockingChatModel;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Native synchronous Anthropic provider leaf.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@SuppressWarnings("checkstyle:IllegalCatch")
public final class AnthropicBlockingChatModel implements BlockingChatModel {

    private static final String PROVIDER = "anthropic";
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
    private static final int HTTP_OVERLOADED = 529;

    private final AnthropicBlockingTransport transport;
    private final ChatModelCapabilities capabilities;
    private final long maxOutputTokens;

    /**
     * Creates a native synchronous Anthropic leaf.
     *
     * @param transport injected synchronous SDK transport
     * @param model bound provider model
     * @param maxOutputTokens positive output-token limit
     */
    public AnthropicBlockingChatModel(
            final AnthropicBlockingTransport transport,
            final String model,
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
    public ChatResponse complete(final ChatRequest request) {
        try {
            requireBoundModel(request);
            return AnthropicWireMapper.toResponse(request, transport.complete(
                    AnthropicWireMapper.toParams(request, capabilities.model(), maxOutputTokens)));
        } catch (final RuntimeException failure) {
            throw mapFailure(failure);
        }
    }

    @Override
    public Stream<ChatChunk> stream(final ChatRequest request) {
        final StreamResponse<RawMessageStreamEvent> response;
        try {
            requireBoundModel(request);
            response = transport.stream(AnthropicWireMapper.toParams(
                    request, capabilities.model(), maxOutputTokens));
            if (response == null) {
                throw invalidResponse();
            }
        } catch (final RuntimeException failure) {
            throw mapFailure(failure);
        }
        final Iterator<RawMessageStreamEvent> events;
        try {
            events = response.stream().iterator();
        } catch (final RuntimeException failure) {
            try {
                response.close();
            } catch (final RuntimeException ignored) {
                // Preserve the original stream-creation failure.
            }
            throw mapFailure(failure);
        }
        final EventSpliterator spliterator = new EventSpliterator(request, events);
        return StreamSupport.stream(spliterator, false).onClose(response::close);
    }

    private void requireBoundModel(final ChatRequest request) {
        if (request == null) {
            throw new ChatValidationException("request must not be null");
        }
        if (!capabilities.model().equals(request.model())) {
            throw new ChatValidationException("request model does not match the configured leaf");
        }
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
        if (cause instanceof AnthropicServiceException exception) {
            return providerFailure(statusCode(exception.statusCode()), retryDirective(exception));
        }
        if (cause instanceof AnthropicIoException || cause instanceof AnthropicRetryableException) {
            return providerFailure(ChatErrorCode.PROVIDER_UNAVAILABLE,
                    RetryDirective.retryableDelayUnknown());
        }
        if (cause instanceof com.anthropic.errors.AnthropicInvalidDataException ||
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
                    HTTP_GATEWAY_TIMEOUT, HTTP_OVERLOADED -> ChatErrorCode.PROVIDER_UNAVAILABLE;
            default -> ChatErrorCode.UNKNOWN;
        };
    }

    private RetryDirective retryDirective(final AnthropicServiceException exception) {
        if (exception.statusCode() == HTTP_TOO_MANY_REQUESTS ||
                exception.statusCode() == HTTP_OVERLOADED ||
                exception.statusCode() >= HTTP_INTERNAL_SERVER_ERROR)
        {
            return exception.headers().values("retry-after").stream().findFirst()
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
        } catch (final NumberFormatException ignored) {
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

    private ChatProviderException providerFailure(
            final ChatErrorCode code,
            final RetryDirective retry)
    {
        return new ChatProviderException(PROVIDER, code, retry);
    }

    private final class EventSpliterator extends Spliterators.AbstractSpliterator<ChatChunk> {

        private final ChatRequest request;
        private final Iterator<RawMessageStreamEvent> events;
        private final Deque<ChatChunk> pending = new ArrayDeque<>();
        private long sequence;
        private Long inputTokens;
        private Long outputTokens;
        private FinishReason finish;
        private boolean terminalSent;

        private EventSpliterator(
                final ChatRequest request,
                final Iterator<RawMessageStreamEvent> events)
        {
            super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL);
            this.request = request;
            this.events = events;
        }

        @Override
        public boolean tryAdvance(final Consumer<? super ChatChunk> action) {
            try {
                while (pending.isEmpty() && events.hasNext()) {
                    translate(events.next());
                }
                if (pending.isEmpty()) {
                    if (!terminalSent) {
                        throw invalidResponse();
                    }
                    return false;
                }
                action.accept(pending.removeFirst());
                return true;
            } catch (final RuntimeException failure) {
                throw mapFailure(failure);
            }
        }

        private void translate(final RawMessageStreamEvent event) {
            event.messageStart().ifPresent(start ->
                    inputTokens = AnthropicWireMapper.totalInputTokens(start.message().usage()));
            event.contentBlockDelta().flatMap(delta -> delta.delta().text())
                    .ifPresent(text -> pending.addLast(new ChatChunk(request.requestId(),
                            sequence++, text.text(), Optional.empty(), Optional.empty(), Map.of())));
            event.messageDelta().ifPresent(delta -> {
                outputTokens = delta.usage().outputTokens();
                delta.delta().stopReason()
                        .ifPresent(value -> finish = AnthropicWireMapper.finishReason(value.value()));
            });
            if (event.messageStop().isPresent()) {
                if (inputTokens == null || outputTokens == null || finish == null || terminalSent) {
                    throw invalidResponse();
                }
                terminalSent = true;
                pending.addLast(new ChatChunk(request.requestId(), sequence++, "",
                        Optional.of(finish),
                        Optional.of(new com.viveworks.appbase.ai.TokenUsage(inputTokens, outputTokens)),
                        Map.of()));
            }
        }
    }
}
