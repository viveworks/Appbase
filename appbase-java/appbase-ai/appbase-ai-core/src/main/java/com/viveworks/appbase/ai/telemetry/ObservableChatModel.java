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

package com.viveworks.appbase.ai.telemetry;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.Usage;
import com.viveworks.appbase.ai.redaction.RedactionPolicy;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The observability-governed {@link ChatModel} decorator. Emits a redacted {@link RedactedEvent} for
 * the outgoing request, for every streamed chunk, and for the terminal outcome (success, error, or
 * cancellation), plus one low-cardinality {@link CallSignal} per call, to an injected
 * {@link TelemetrySink}. Every emission is built from a {@link RedactionPolicy}-scrubbed copy of the
 * real content; the real request, response, and chunks delivered to the delegate and the subscriber
 * are never altered.
 *
 * <p>The terminal {@link CallSignal} is emitted exactly once per call, guarded the same way
 * {@code BudgetingChatModel} guards its reconciliation: whichever of completion, error, or
 * cancellation is observed first wins, and every later signal is a no-op.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class ObservableChatModel implements ChatModel {

    private static final String CANCELLED_SUMMARY = "[cancelled]";
    private static final String MESSAGE_SEPARATOR = " | ";

    private final ChatModel delegate;
    private final RedactionPolicy redactionPolicy;
    private final TelemetrySink sink;

    /**
     * Creates the decorator.
     *
     * @param delegate        the {@link ChatModel} to observe
     * @param redactionPolicy scrubs request, response, chunk, and error content before it is recorded
     * @param sink            where redacted events and call signals are recorded
     */
    public ObservableChatModel(
            final ChatModel delegate, final RedactionPolicy redactionPolicy, final TelemetrySink sink) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.redactionPolicy = Objects.requireNonNull(redactionPolicy, "redactionPolicy must not be null");
        this.sink = Objects.requireNonNull(sink, "sink must not be null");
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return delegate.capabilities();
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        recordRequest(request);
        final long startNanos = System.nanoTime();
        final AtomicBoolean concluded = new AtomicBoolean(false);
        final String provider = delegate.capabilities().providerName();
        return delegate
                .complete(request)
                .doOnNext(response -> {
                    if (concluded.compareAndSet(false, true)) {
                        recordEvent(EventStage.RESPONSE, response.message());
                        recordCall(provider, request.model(), CallOutcome.SUCCESS, startNanos, response.usage());
                    }
                })
                .doOnError(error -> {
                    if (concluded.compareAndSet(false, true)) {
                        recordEvent(EventStage.ERROR, error.getMessage());
                        recordCall(provider, request.model(), CallOutcome.ERROR, startNanos, null);
                    }
                })
                .doOnCancel(() -> {
                    if (concluded.compareAndSet(false, true)) {
                        recordEvent(EventStage.CANCELLED, CANCELLED_SUMMARY);
                        recordCall(provider, request.model(), CallOutcome.CANCELLED, startNanos, null);
                    }
                });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        recordRequest(request);
        final long startNanos = System.nanoTime();
        final AtomicBoolean concluded = new AtomicBoolean(false);
        final AtomicReference<Usage> lastUsage = new AtomicReference<>(null);
        final String provider = delegate.capabilities().providerName();
        return delegate
                .stream(request)
                .doOnNext(chunk -> {
                    recordEvent(EventStage.CHUNK, chunk.deltaContent());
                    if (chunk.usage() != null) {
                        lastUsage.set(chunk.usage());
                    }
                })
                .doOnComplete(() -> {
                    if (concluded.compareAndSet(false, true)) {
                        recordCall(
                                provider, request.model(), CallOutcome.SUCCESS, startNanos, lastUsage.get());
                    }
                })
                .doOnError(error -> {
                    if (concluded.compareAndSet(false, true)) {
                        recordEvent(EventStage.ERROR, error.getMessage());
                        recordCall(provider, request.model(), CallOutcome.ERROR, startNanos, null);
                    }
                })
                .doOnCancel(() -> {
                    if (concluded.compareAndSet(false, true)) {
                        recordEvent(EventStage.CANCELLED, CANCELLED_SUMMARY);
                        recordCall(provider, request.model(), CallOutcome.CANCELLED, startNanos, lastUsage.get());
                    }
                });
    }

    private void recordRequest(final ChatRequest request) {
        final String formatted = request.messages().stream()
                .map(this::formatMessage)
                .collect(Collectors.joining(MESSAGE_SEPARATOR));
        recordEvent(EventStage.REQUEST, formatted);
    }

    private String formatMessage(final ChatMessage message) {
        return message.role() + ": " + message.content();
    }

    private void recordEvent(final EventStage stage, final ChatMessage message) {
        recordEvent(stage, formatMessage(message));
    }

    private void recordEvent(final EventStage stage, final String rawText) {
        final String safeRawText = rawText == null ? "" : rawText;
        sink.recordEvent(new RedactedEvent(stage, redactionPolicy.redact(safeRawText)));
    }

    private void recordCall(
            final String provider,
            final String model,
            final CallOutcome outcome,
            final long startNanos,
            final Usage usage) {
        final Duration latency = Duration.ofNanos(Math.max(0, System.nanoTime() - startNanos));
        sink.recordCall(new CallSignal(provider, model, outcome, latency, usage));
    }
}
