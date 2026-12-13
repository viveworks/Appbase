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
import com.viveworks.appbase.ai.Usage;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The budget-governed {@link ChatModel} decorator. Reserves the estimated usage before any provider
 * I/O, invokes the wrapped {@link ChatModel} exactly once, and reconciles the reservation exactly
 * once: with the actual usage on a successful completion, with zero usage on a definite provider
 * failure (the provider told us it produced nothing), or as an {@link AmbiguousOutcome} if the
 * subscriber cancels while the call is in flight (the provider's own outcome is then unknown). A
 * refused reservation ({@link BudgetExceededException}) performs no provider I/O at all.
 *
 * <p>Settlement on cancellation is best-effort and asynchronous, decoupled from the cancel signal
 * itself, since neither {@code Mono} nor {@code Flux} lets a {@code doOnCancel} hook delay
 * cancellation on an in-flight subscription.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class BudgetingChatModel implements ChatModel {

    private static final Usage ZERO_USAGE = new Usage(0, 0, 0, BigDecimal.ZERO);

    private final ChatModel delegate;
    private final BudgetLedger ledger;
    private final BudgetIdentityResolver identityResolver;
    private final UsageEstimator usageEstimator;

    public BudgetingChatModel(
            final ChatModel delegate,
            final BudgetLedger ledger,
            final BudgetIdentityResolver identityResolver,
            final UsageEstimator usageEstimator) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.identityResolver = Objects.requireNonNull(identityResolver, "identityResolver must not be null");
        this.usageEstimator = Objects.requireNonNull(usageEstimator, "usageEstimator must not be null");
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return delegate.capabilities();
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final BudgetIdentity identity = identityResolver.resolve(request);
        final Usage estimatedUsage = usageEstimator.estimate(request);
        return ledger.reserve(identity, estimatedUsage).flatMap(reservation -> {
            final AtomicBoolean settled = new AtomicBoolean(false);
            return delegate
                    .complete(request)
                    .flatMap(response -> settleOnce(reservation, settled, response.usage(), false)
                            .thenReturn(response))
                    .onErrorResume(error -> settleOnce(reservation, settled, ZERO_USAGE, false)
                            .then(Mono.error(error)))
                    .doOnCancel(() -> settleOnce(reservation, settled, null, true)
                            .subscribe(outcome -> { }, ignoredError -> { }));
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final BudgetIdentity identity = identityResolver.resolve(request);
        final Usage estimatedUsage = usageEstimator.estimate(request);
        return ledger.reserve(identity, estimatedUsage).flatMapMany(reservation -> {
            final AtomicBoolean settled = new AtomicBoolean(false);
            final AtomicReference<Usage> lastUsage = new AtomicReference<>(ZERO_USAGE);
            return delegate
                    .stream(request)
                    .doOnNext(chunk -> {
                        if (chunk.usage() != null) {
                            lastUsage.set(chunk.usage());
                        }
                    })
                    .doOnComplete(() -> settleOnce(reservation, settled, lastUsage.get(), false)
                            .subscribe(outcome -> { }, ignoredError -> { }))
                    .doOnError(error -> settleOnce(reservation, settled, ZERO_USAGE, false)
                            .subscribe(outcome -> { }, ignoredError -> { }))
                    .doOnCancel(() -> settleOnce(reservation, settled, null, true)
                            .subscribe(outcome -> { }, ignoredError -> { }));
        });
    }

    /** Settles {@code reservation} on whichever signal arrives first; every later signal is a no-op. */
    private Mono<ReconciliationOutcome> settleOnce(
            final BudgetReservation reservation, final AtomicBoolean settled, final Usage usage,
            final boolean ambiguous) {
        if (!settled.compareAndSet(false, true)) {
            return Mono.empty();
        }
        return ledger.reconcile(reservation.token(), reservation.version(), usage, ambiguous);
    }
}
