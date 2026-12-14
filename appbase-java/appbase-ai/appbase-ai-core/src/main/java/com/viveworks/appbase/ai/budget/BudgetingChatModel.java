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

package com.viveworks.appbase.ai.budget;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.RetryDirective;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link ChatModel} decorator that authorizes a budget reservation strictly before delegating to
 * the wrapped provider, and reconciles that one reservation exactly once from the delegate's real,
 * terminal outcome. A refused reservation never reaches the delegate: {@link #complete} and
 * {@link #stream} estimate and call {@link BudgetLedger#reserve} synchronously, inside the
 * publisher's own assembly, strictly before the delegate is ever invoked, so a refusal short
 * circuits the whole call -- and a second call racing the same request identity while the first is
 * still active is refused the same way, rather than invoking the delegate a second time under one
 * shared reservation.
 *
 * <p>Delegate invocation itself -- including a synchronous throw or a null publisher -- is folded
 * into the same reconciled publisher boundary as the rest of the call, so none of those outcomes
 * can strand the reservation ACTIVE. Reconciliation happens exactly once per call, from whichever
 * terminal signal results: a response (or terminal chunk) reconciles {@link BudgetOutcome.Actual}
 * from its reported usage; an empty completion, a null or synchronously-thrown delegate publisher,
 * or a failure the configured {@link BudgetOutcomeClassifier} cannot map to a definitely-free
 * outcome all reconcile conservatively rather than risk treating unknown provider work as free. A
 * cancellation is never, by itself, proof that the provider performed no billable work -- it
 * reconciles {@link BudgetOutcome#AMBIGUOUS}, unless a stream had already captured a terminal
 * usage-bearing chunk before being cancelled, in which case that real usage is charged instead.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BudgetingChatModel implements ChatModel {

    private static final String DECORATOR_PROVIDER_ID = "budgeting-chat-model";

    /**
     * In-flight single-flight tracking shared by every {@link BudgetingChatModel} instance wrapping
     * the same {@link BudgetLedger}, keyed by ledger identity so two decorators wrapping different
     * ledgers never contend on each other's keys. Instance-local tracking would miss a concurrent
     * duplicate call made through a second decorator instance wrapping the same ledger -- both
     * would authorize independently, since the ledger's own {@code reserve()} is deliberately
     * idempotent for a still-ACTIVE key (to tolerate a caller's own retried call), not a guard
     * against two genuinely distinct delegate invocations racing each other.
     */
    private static final ConcurrentMap<BudgetLedger, ConcurrentMap<BudgetKey, Boolean>> IN_FLIGHT_KEYS_BY_LEDGER =
            new ConcurrentHashMap<>();

    private final ChatModel delegate;
    private final BudgetLedger ledger;
    private final BudgetScope scope;
    private final BudgetEstimator estimator;
    private final BudgetOutcomeClassifier classifier;
    private final ConcurrentMap<BudgetKey, Boolean> inFlightKeys;

    /**
     * Creates a budget-authorizing decorator bound to one budget scope.
     *
     * @param delegate wrapped provider-neutral model
     * @param ledger budget ledger authorizing and reconciling every call
     * @param scope fixed tenant/principal/scope this instance authorizes against
     * @param estimator pre-I/O unit estimator
     * @param classifier failure/cancellation outcome classifier
     */
    public BudgetingChatModel(final ChatModel delegate, final BudgetLedger ledger,
                              final BudgetScope scope, final BudgetEstimator estimator,
                              final BudgetOutcomeClassifier classifier)
    {
        if (delegate == null) {
            throw new ChatValidationException("delegate must not be null");
        }
        if (ledger == null) {
            throw new ChatValidationException("ledger must not be null");
        }
        if (scope == null) {
            throw new ChatValidationException("scope must not be null");
        }
        if (estimator == null) {
            throw new ChatValidationException("estimator must not be null");
        }
        if (classifier == null) {
            throw new ChatValidationException("classifier must not be null");
        }
        this.delegate = delegate;
        this.ledger = ledger;
        this.scope = scope;
        this.estimator = estimator;
        this.classifier = classifier;
        this.inFlightKeys = IN_FLIGHT_KEYS_BY_LEDGER.computeIfAbsent(ledger, ignored -> new ConcurrentHashMap<>());
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return delegate.capabilities();
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        if (request == null) {
            throw new ChatValidationException("request must not be null");
        }
        return Mono.defer(() -> {
            final BudgetReservation reservation = authorize(request);
            final AtomicBoolean reconciled = new AtomicBoolean();
            return invokeComplete(request)
                    .switchIfEmpty(Mono.error(invalidDelegateResponseFailure()))
                    .flatMap(response -> {
                        reconcileOnce(reconciled, reservation, new BudgetOutcome.Actual(response.usage()));
                        return Mono.just(response);
                    })
                    .doOnError(failure -> reconcileOnce(reconciled, reservation,
                            classifier.classify(failure)))
                    .doOnCancel(() -> reconcileOnce(reconciled, reservation, BudgetOutcome.AMBIGUOUS));
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        if (request == null) {
            throw new ChatValidationException("request must not be null");
        }
        return Flux.defer(() -> {
            final BudgetReservation reservation = authorize(request);
            final AtomicBoolean reconciled = new AtomicBoolean();
            final AtomicReference<BudgetOutcome.Actual> terminalUsage = new AtomicReference<>();
            return invokeStream(request)
                    .doOnNext(chunk -> chunk.usage()
                            .ifPresent(usage -> terminalUsage.set(new BudgetOutcome.Actual(usage))))
                    .concatWith(Mono.<ChatChunk>defer(() -> {
                        final BudgetOutcome.Actual actual = terminalUsage.get();
                        reconcileOnce(reconciled, reservation,
                                actual == null ? BudgetOutcome.AMBIGUOUS : actual);
                        return Mono.empty();
                    }))
                    .doOnError(failure -> reconcileOnce(reconciled, reservation,
                            classifier.classify(failure)))
                    .doOnCancel(() -> reconcileOnce(reconciled, reservation,
                            cancellationOutcome(terminalUsage.get())));
        });
    }

    private BudgetReservation authorize(final ChatRequest request) {
        final BudgetKey key = new BudgetKey(scope, request.requestId());
        if (inFlightKeys.putIfAbsent(key, Boolean.TRUE) != null) {
            throw new ConcurrentDuplicateCallException(key);
        }
        return reserveOrRelease(key, request);
    }

    @SuppressWarnings("checkstyle:IllegalCatch")
    private BudgetReservation reserveOrRelease(final BudgetKey key, final ChatRequest request) {
        try {
            final long estimatedUnits = estimator.estimateUnits(request);
            return ledger.reserve(key, estimatedUnits);
        } catch (final RuntimeException refusal) {
            inFlightKeys.remove(key);
            throw refusal;
        }
    }

    private void reconcileOnce(final AtomicBoolean reconciled, final BudgetReservation reservation,
                               final BudgetOutcome outcome)
    {
        if (reconciled.compareAndSet(false, true)) {
            try {
                ledger.reconcile(reservation, outcome);
            } finally {
                inFlightKeys.remove(reservation.key());
            }
        }
    }

    /**
     * Invokes the delegate's {@link ChatModel#complete} strictly inside the same publisher
     * boundary the rest of the call reconciles from, so a synchronous throw or a null publisher
     * still reconciles instead of escaping before the reconciliation operators are ever attached.
     *
     * @param request validated request being completed
     * @return a publisher that always signals, never throws
     */
    @SuppressWarnings("checkstyle:IllegalCatch")
    private Mono<ChatResponse> invokeComplete(final ChatRequest request) {
        final Mono<ChatResponse> published;
        try {
            published = delegate.complete(request);
        } catch (final RuntimeException failure) {
            return Mono.error(failure);
        }
        return published == null ? Mono.error(invalidDelegateResponseFailure()) : published;
    }

    /**
     * Invokes the delegate's {@link ChatModel#stream} strictly inside the same publisher boundary
     * the rest of the call reconciles from, so a synchronous throw or a null publisher still
     * reconciles instead of escaping before the reconciliation operators are ever attached.
     *
     * @param request validated request being streamed
     * @return a publisher that always signals, never throws
     */
    @SuppressWarnings("checkstyle:IllegalCatch")
    private Flux<ChatChunk> invokeStream(final ChatRequest request) {
        final Flux<ChatChunk> published;
        try {
            published = delegate.stream(request);
        } catch (final RuntimeException failure) {
            return Flux.error(failure);
        }
        return published == null ? Flux.error(invalidDelegateResponseFailure()) : published;
    }

    private static BudgetOutcome cancellationOutcome(final BudgetOutcome.Actual capturedUsage) {
        return capturedUsage == null ? BudgetOutcome.AMBIGUOUS : capturedUsage;
    }

    private static ChatProviderException invalidDelegateResponseFailure() {
        return new ChatProviderException(DECORATOR_PROVIDER_ID, ChatErrorCode.INVALID_RESPONSE,
                RetryDirective.nonRetryable());
    }
}
