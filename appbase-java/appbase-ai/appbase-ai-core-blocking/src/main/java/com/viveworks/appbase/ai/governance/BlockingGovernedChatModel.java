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
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.blocking.BlockingChatModel;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Native synchronous request/response redaction and content-free telemetry decorator.
 * It never adapts through Reactor or invokes the reactive chat SPI.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@SuppressWarnings("checkstyle:IllegalCatch")
public final class BlockingGovernedChatModel implements BlockingChatModel {

    private static final int MAX_TELEMETRY_ALLOWLIST_SIZE = 32;
    private static final String OTHER_TELEMETRY_DIMENSION = "other";
    private static final Pattern TELEMETRY_DIMENSION = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern SECRET_LIKE_TELEMETRY_DIMENSION = Pattern.compile(
            "(?i)(secret|token|password|passwd|credential|bearer|api[-_.]?key|^sk[-_.])");
    private static final Pattern JWT_LIKE_TELEMETRY_DIMENSION = Pattern.compile(
            "^eyJ[A-Za-z0-9_-]{2,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}$");

    private final BlockingChatModel delegate;
    private final ChatRedactor redactor;
    private final ChatTelemetry telemetry;
    private final LongSupplier nanoTime;
    private final ChatModelCapabilities capabilities;
    private final String telemetryProvider;
    private final String telemetryModel;

    /**
     * Creates a native blocking governance decorator with redacted telemetry dimensions.
     *
     * @param delegate native blocking provider leaf
     * @param redactor bidirectional redaction policy
     * @param telemetry content-free observation sink
     */
    public BlockingGovernedChatModel(
            final BlockingChatModel delegate,
            final ChatRedactor redactor,
            final ChatTelemetry telemetry)
    {
        this(delegate, redactor, telemetry, System::nanoTime, Set.of(), Set.of());
    }

    /**
     * Creates a native blocking governance decorator with bounded telemetry allow-lists.
     *
     * @param delegate native blocking provider leaf
     * @param redactor bidirectional redaction policy
     * @param telemetry content-free observation sink
     * @param allowedProviders bounded provider dimensions
     * @param allowedModels bounded model dimensions
     */
    public BlockingGovernedChatModel(
            final BlockingChatModel delegate,
            final ChatRedactor redactor,
            final ChatTelemetry telemetry,
            final Set<String> allowedProviders,
            final Set<String> allowedModels)
    {
        this(delegate, redactor, telemetry, System::nanoTime, allowedProviders, allowedModels);
    }

    BlockingGovernedChatModel(
            final BlockingChatModel delegate,
            final ChatRedactor redactor,
            final ChatTelemetry telemetry,
            final LongSupplier nanoTime,
            final Set<String> allowedProviders,
            final Set<String> allowedModels)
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
    public ChatResponse complete(final ChatRequest request) {
        final Observation observation = new Observation(ChatTelemetryEvent.Operation.COMPLETE);
        try {
            final ChatResponse response = safeResponse(delegate.complete(safeRequest(request)));
            observation.usage.set(Optional.of(response.usage()));
            return response;
        } catch (final RuntimeException failure) {
            observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR);
            throw safeFailure(failure);
        } finally {
            observation.finish();
        }
    }

    @Override
    public Stream<ChatChunk> stream(final ChatRequest request) {
        final Observation observation = new Observation(ChatTelemetryEvent.Operation.STREAM);
        final ChatStreamRedactor streamRedactor;
        try {
            streamRedactor = safeStreamRedactor();
        } catch (final RuntimeException failure) {
            observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR);
            observation.finish();
            throw safeFailure(failure);
        }

        final ChatRequest safeRequest;
        final Stream<ChatChunk> providerStream;
        final Iterator<ChatChunk> provider;
        try {
            safeRequest = safeRequest(request);
            providerStream = delegate.stream(safeRequest);
            if (providerStream == null) {
                throw new ChatRedactionException();
            }
            provider = providerStream.iterator();
        } catch (final RuntimeException failure) {
            safeCancel(streamRedactor);
            observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR);
            observation.finish();
            throw safeFailure(failure);
        }

        final GovernedSpliterator spliterator = new GovernedSpliterator(
                provider, providerStream, safeRequest, streamRedactor, observation);
        return StreamSupport.stream(spliterator, false).onClose(spliterator::close);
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

    private static void safeCancel(final ChatStreamRedactor streamRedactor) {
        try {
            streamRedactor.cancel();
        } catch (final RuntimeException ignored) {
            // Redactor cleanup must not hide the caller's result.
        }
    }

    private static ChatChunk requireMatchingRequest(
            final ChatRequest request,
            final ChatChunk chunk)
    {
        if (chunk == null || !request.requestId().equals(chunk.requestId())) {
            throw new ChatRedactionException();
        }
        return chunk;
    }

    private RuntimeException safeFailure(final Throwable failure) {
        try {
            return freshSafeFailure(redactor.redactFailure(failure));
        } catch (final RuntimeException ignored) {
            return new ChatRedactionException();
        }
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
                values.stream().allMatch(BlockingGovernedChatModel::validTelemetryDimension);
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
        private final long startedAt = nanoTime.getAsLong();
        private final AtomicReference<ChatTelemetryEvent.Outcome> outcome =
                new AtomicReference<>(ChatTelemetryEvent.Outcome.SUCCESS);
        private final AtomicReference<Optional<TokenUsage>> usage =
                new AtomicReference<>(Optional.empty());
        private final AtomicBoolean finished = new AtomicBoolean();

        private Observation(final ChatTelemetryEvent.Operation operation) {
            this.operation = operation;
        }

        private void finish() {
            if (finished.compareAndSet(false, true)) {
                final long elapsed = Math.max(0, nanoTime.getAsLong() - startedAt);
                try {
                    telemetry.record(new ChatTelemetryEvent(telemetryProvider, telemetryModel,
                            operation, outcome.get(), elapsed, usage.get()));
                } catch (final RuntimeException ignored) {
                    // Telemetry must not alter the governed call result.
                }
            }
        }
    }

    private final class GovernedSpliterator extends Spliterators.AbstractSpliterator<ChatChunk> {

        private final Iterator<ChatChunk> provider;
        private final Stream<ChatChunk> providerStream;
        private final ChatRequest request;
        private final ChatStreamRedactor streamRedactor;
        private final Observation observation;
        private final Deque<ChatChunk> pending = new ArrayDeque<>();
        private final AtomicBoolean closed = new AtomicBoolean();
        private boolean providerDone;
        private boolean exhausted;

        private GovernedSpliterator(
                final Iterator<ChatChunk> provider,
                final Stream<ChatChunk> providerStream,
                final ChatRequest request,
                final ChatStreamRedactor streamRedactor,
                final Observation observation)
        {
            super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL);
            this.provider = provider;
            this.providerStream = providerStream;
            this.request = request;
            this.streamRedactor = streamRedactor;
            this.observation = observation;
        }

        @Override
        public boolean tryAdvance(final Consumer<? super ChatChunk> action) {
            try {
                fillPending();
                if (pending.isEmpty()) {
                    exhausted = true;
                    observation.finish();
                    return false;
                }
                final ChatChunk chunk = pending.removeFirst();
                chunk.usage().ifPresent(usage -> observation.usage.set(Optional.of(usage)));
                action.accept(chunk);
                return true;
            } catch (final RuntimeException failure) {
                observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR);
                observation.finish();
                throw safeFailure(failure);
            }
        }

        private void fillPending() {
            while (pending.isEmpty() && !providerDone) {
                if (provider.hasNext()) {
                    final ChatChunk chunk = requireMatchingRequest(request, provider.next());
                    pending.addAll(safeChunks(streamRedactor.redact(chunk)));
                    if (chunk.finishReason().isPresent()) {
                        providerDone = true;
                    }
                } else {
                    providerDone = true;
                }
                if (providerDone) {
                    pending.addAll(safeChunks(streamRedactor.complete()));
                }
            }
        }

        private void close() {
            if (closed.compareAndSet(false, true)) {
                if (!exhausted) {
                    observation.outcome.set(ChatTelemetryEvent.Outcome.CANCELLED);
                }
                RuntimeException closeFailure = null;
                try {
                    providerStream.close();
                } catch (final RuntimeException failure) {
                    observation.outcome.set(ChatTelemetryEvent.Outcome.ERROR);
                    closeFailure = safeFailure(failure);
                } finally {
                    safeCancel(streamRedactor);
                    observation.finish();
                }
                if (closeFailure != null) {
                    throw closeFailure;
                }
            }
        }
    }
}
