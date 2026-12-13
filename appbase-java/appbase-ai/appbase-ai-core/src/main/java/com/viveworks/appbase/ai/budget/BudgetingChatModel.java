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
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatValidationException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link ChatModel} decorator that authorizes a budget reservation strictly before delegating to
 * the wrapped provider, and reconciles that one reservation exactly once from the delegate's
 * real, terminal outcome. A refused reservation never reaches the delegate: {@link #complete} and
 * {@link #stream} estimate and call {@link BudgetLedger#reserve} synchronously, inside the
 * publisher's own assembly, strictly before the delegate is ever touched, so a refusal short
 * circuits the whole call.
 *
 * <p>Reconciliation happens exactly once per call, from whichever terminal signal the delegate's
 * publisher actually produces: a response (or terminal chunk) reconciles {@link
 * BudgetOutcome.Actual} from its reported usage; a cancellation reconciles {@link
 * BudgetOutcome#RELEASED}; and a failure reconciles whatever the configured {@link
 * BudgetOutcomeClassifier} maps it to. A stream that completes without ever reporting terminal
 * usage reconciles {@link BudgetOutcome#AMBIGUOUS} rather than silently assuming success was
 * free.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BudgetingChatModel implements ChatModel {

    private final ChatModel delegate;
    private final BudgetLedger ledger;
    private final BudgetScope scope;
    private final BudgetEstimator estimator;
    private final BudgetOutcomeClassifier classifier;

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
            return delegate.complete(request)
                    .flatMap(response -> {
                        reconcileOnce(reconciled, reservation, new BudgetOutcome.Actual(response.usage()));
                        return Mono.just(response);
                    })
                    .doOnError(failure -> reconcileOnce(reconciled, reservation,
                            classifier.classify(failure)))
                    .doOnCancel(() -> reconcileOnce(reconciled, reservation, BudgetOutcome.RELEASED));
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
            return delegate.stream(request)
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
                    .doOnCancel(() -> reconcileOnce(reconciled, reservation, BudgetOutcome.RELEASED));
        });
    }

    private BudgetReservation authorize(final ChatRequest request) {
        final BudgetKey key = new BudgetKey(scope, request.requestId());
        final long estimatedUnits = estimator.estimateUnits(request);
        return ledger.reserve(key, estimatedUnits);
    }

    private void reconcileOnce(final AtomicBoolean reconciled, final BudgetReservation reservation,
                               final BudgetOutcome outcome)
    {
        if (reconciled.compareAndSet(false, true)) {
            ledger.reconcile(reservation, outcome);
        }
    }
}
