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

package com.viveworks.appbase.ai.governance;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.TokenUsage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Enforces request-before-provider and response-before-caller redaction for every reactive path.
 * Streaming redaction preserves content order and backpressure but may delay a possible sensitive
 * suffix and reshape provider chunk boundaries until the suffix is provably safe. Telemetry is
 * emitted exactly once per subscription and contains structural dimensions only.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class GovernedChatModel implements ChatModel {

    private static final int MAX_TELEMETRY_ALLOWLIST_SIZE = 32;
    private static final String OTHER_TELEMETRY_DIMENSION = "other";
    private static final Pattern TELEMETRY_DIMENSION =
            Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern SECRET_LIKE_TELEMETRY_DIMENSION = Pattern.compile(
            "(?i)(secret|token|password|passwd|credential|bearer|api[-_.]?key|^sk[-_.])");
    private static final Pattern JWT_LIKE_TELEMETRY_DIMENSION = Pattern.compile(
            "^eyJ[A-Za-z0-9_-]{2,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}$");

    private final ChatModel delegate;
    private final ChatRedactor redactor;
    private final ChatTelemetry telemetry;
    private final LongSupplier nanoTime;
    private final ChatModelCapabilities capabilities;
    private final String telemetryProvider;
    private final String telemetryModel;

    /**
     * Creates a governed model using monotonic system time.
     *
     * @param delegate provider leaf
     * @param redactor mandatory bidirectional policy
     * @param telemetry content-free observation sink
     */
    public GovernedChatModel(final ChatModel delegate, final ChatRedactor redactor,
                             final ChatTelemetry telemetry)
    {
        this(delegate, redactor, telemetry, System::nanoTime, Set.of(), Set.of());
    }

    /**
     * Creates a governed model with explicitly bounded telemetry dimensions. Values not present in
     * the allow-lists are reported as {@code other}.
     *
     * @param delegate provider leaf
     * @param redactor mandatory bidirectional policy
     * @param telemetry content-free observation sink
     * @param allowedProviders bounded provider dimensions
     * @param allowedModels bounded model dimensions
     */
    public GovernedChatModel(final ChatModel delegate, final ChatRedactor redactor,
                             final ChatTelemetry telemetry, final Set<String> allowedProviders,
                             final Set<String> allowedModels)
    {
        this(delegate, redactor, telemetry, System::nanoTime, allowedProviders, allowedModels);
    }

    GovernedChatModel(final ChatModel delegate, final ChatRedactor redactor,
                      final ChatTelemetry telemetry, final LongSupplier nanoTime)
    {
        this(delegate, redactor, telemetry, nanoTime, Set.of(), Set.of());
    }

    GovernedChatModel(final ChatModel delegate, final ChatRedactor redactor,
                      final ChatTelemetry telemetry, final LongSupplier nanoTime,
                      final Set<String> allowedProviders, final Set<String> allowedModels)
    {
        if (delegate == null || redactor == null || telemetry == null || nanoTime == null ||
                !validAllowList(allowedProviders) || !validAllowList(allowedModels))
        {
            throw new IllegalArgumentException(
                    "governed model collaborators and telemetry allow-lists must be valid");
        }
        this.delegate = delegate;
        this.redactor = redactor;
        this.telemetry = telemetry;
        this.nanoTime = nanoTime;
        this.capabilities = delegate.capabilities();
        this.telemetryProvider = safeDimension(capabilities.provider(), allowedProviders);
        this.telemetryModel = safeDimension(capabilities.model(), allowedModels);
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        return Mono.defer(() -> {
            final Observation observation = new Observation(ChatTelemetryEvent.Operation.COMPLETE);
            return Mono.defer(() -> delegate.complete(safeRequest(request)))
                    .map(response -> {
                        final ChatResponse safe = safeResponse(response);
                        observation.usage.set(Optional.of(safe.usage()));
                        return safe;
                    })
                    .onErrorResume(this::safeMonoFailure)
                    .doOnError(ignored -> observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR))
                    .doFinally(observation::finish);
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            final Observation observation = new Observation(ChatTelemetryEvent.Operation.STREAM);
            return Mono.fromCallable(this::safeStreamRedactor)
                    .flatMapMany(streamRedactor -> {
                        final AtomicBoolean disposed = new AtomicBoolean();
                        return Flux.defer(() -> {
                            final ChatRequest safeRequest = safeRequest(request);
                            return delegate.stream(safeRequest)
                                    .map(chunk -> requireMatchingRequest(safeRequest, chunk))
                                    .takeUntil(chunk -> chunk.finishReason().isPresent())
                                    .concatMapIterable(chunk ->
                                            safeChunks(streamRedactor.redact(chunk)), 1)
                                    .concatWith(Flux.defer(() -> Flux.fromIterable(
                                            safeChunks(streamRedactor.complete()))))
                                    .doOnNext(chunk -> chunk.usage().ifPresent(usage ->
                                            observation.usage.set(Optional.of(usage))));
                        }).doFinally(signal -> dispose(streamRedactor, disposed));
                    })
                    .onErrorResume(this::safeFluxFailure)
                    .doOnError(ignored -> observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR))
                    .doFinally(observation::finish);
        });
    }

    private ChatRequest safeRequest(final ChatRequest request) {
        final ChatRequest safe = redactor.redactRequest(request);
        if (safe == null) {
            throw new ChatRedactionException();
        }
        return safe;
    }

    private ChatResponse safeResponse(final ChatResponse response) {
        final ChatResponse safe = redactor.redactResponse(response);
        if (safe == null) {
            throw new ChatRedactionException();
        }
        return safe;
    }

    private ChatStreamRedactor safeStreamRedactor() {
        final ChatStreamRedactor safe = redactor.newStreamRedactor();
        if (safe == null) {
            throw new ChatRedactionException();
        }
        return safe;
    }

    private static List<ChatChunk> safeChunks(final List<ChatChunk> chunks) {
        if (chunks == null || chunks.stream().anyMatch(chunk -> chunk == null)) {
            throw new ChatRedactionException();
        }
        return List.copyOf(chunks);
    }

    private static ChatChunk requireMatchingRequest(final ChatRequest request,
                                                    final ChatChunk chunk)
    {
        if (chunk == null || !request.requestId().equals(chunk.requestId())) {
            throw new ChatRedactionException();
        }
        return chunk;
    }

    private static void dispose(final ChatStreamRedactor streamRedactor,
                                final AtomicBoolean disposed)
    {
        if (disposed.compareAndSet(false, true)) {
            Mono.fromRunnable(streamRedactor::cancel)
                    .onErrorComplete()
                    .subscribe();
        }
    }

    private <T> Mono<T> safeMonoFailure(final Throwable failure) {
        return safeFailure(failure).flatMap(safe -> Mono.error(safe));
    }

    private <T> Flux<T> safeFluxFailure(final Throwable failure) {
        return safeFailure(failure).flatMapMany(safe -> Flux.error(safe));
    }

    private Mono<RuntimeException> safeFailure(final Throwable failure) {
        return Mono.fromCallable(() -> redactor.redactFailure(failure))
                .map(GovernedChatModel::freshSafeFailure)
                .switchIfEmpty(Mono.fromSupplier(ChatRedactionException::new))
                .onErrorReturn(new ChatRedactionException());
    }

    private static RuntimeException freshSafeFailure(final RuntimeException failure) {
        if (failure instanceof ChatProviderException providerFailure) {
            return new ChatProviderException("redacted-provider", providerFailure.errorCode(),
                    providerFailure.retryDirective());
        }
        return new ChatRedactionException();
    }

    private static boolean validAllowList(final Set<String> values) {
        return values != null && values.size() <= MAX_TELEMETRY_ALLOWLIST_SIZE &&
                values.stream().allMatch(GovernedChatModel::validTelemetryDimension);
    }

    private static String safeDimension(final String value, final Set<String> allowed) {
        return validTelemetryDimension(value) && allowed.contains(value) ?
                value : OTHER_TELEMETRY_DIMENSION;
    }

    private static boolean validTelemetryDimension(final String value) {
        return value != null && TELEMETRY_DIMENSION.matcher(value).matches() &&
                !OTHER_TELEMETRY_DIMENSION.equals(value) &&
                !SECRET_LIKE_TELEMETRY_DIMENSION.matcher(value).find() &&
                !JWT_LIKE_TELEMETRY_DIMENSION.matcher(value).matches();
    }

    private final class Observation {
        private final ChatTelemetryEvent.Operation operation;
        private final long startedAt;
        private final AtomicReference<ChatTelemetryEvent.Outcome> outcome =
                new AtomicReference<>(ChatTelemetryEvent.Outcome.SUCCESS);
        private final AtomicReference<Optional<TokenUsage>> usage =
                new AtomicReference<>(Optional.empty());

        private Observation(final ChatTelemetryEvent.Operation operation) {
            this.operation = operation;
            this.startedAt = nanoTime.getAsLong();
        }

        private void finish(final SignalType signal) {
            if (signal == SignalType.CANCEL) {
                outcome.set(ChatTelemetryEvent.Outcome.CANCELLED);
            }
            final long elapsed = Math.max(0, nanoTime.getAsLong() - startedAt);
            final ChatTelemetryEvent event = new ChatTelemetryEvent(telemetryProvider,
                    telemetryModel, operation, outcome.get(), elapsed, usage.get());
            Mono.fromRunnable(() -> telemetry.record(event))
                    .onErrorComplete()
                    .subscribe();
        }
    }
}
