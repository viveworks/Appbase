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

import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.Usage;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import reactor.core.publisher.Mono;

/**
 * The deterministic, single-process, in-memory {@link BudgetLedger}: the first ledger this epic
 * ships, suitable for local use and tests. Every {@link BudgetIdentity} whose {@code tenantId},
 * {@code principalId}, and {@code budgetScope} match shares one running total, capped at a single
 * configured limit; {@code requestId} distinguishes reservations for idempotency but does not widen
 * the cap. All mutation is serialized behind one monitor, so concurrent reservations near the cap
 * resolve deterministically rather than racing.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class InMemoryBudgetLedger implements BudgetLedger {

    private final Object lock = new Object();
    private final BigDecimal costCapUsdPerBucket;
    private final Map<BucketKey, BigDecimal> reservedCostUsdByBucket = new HashMap<>();
    private final Map<ReservationToken, ReservationState> stateByToken = new HashMap<>();

    public InMemoryBudgetLedger(final BigDecimal costCapUsdPerBucket) {
        Objects.requireNonNull(costCapUsdPerBucket, "costCapUsdPerBucket must not be null");
        if (costCapUsdPerBucket.signum() < 0) {
            throw new ChatValidationException("costCapUsdPerBucket", "must not be negative");
        }
        this.costCapUsdPerBucket = costCapUsdPerBucket;
    }

    @Override
    public Mono<BudgetReservation> reserve(final BudgetIdentity identity, final Usage estimatedUsage) {
        Objects.requireNonNull(identity, "identity must not be null");
        Objects.requireNonNull(estimatedUsage, "estimatedUsage must not be null");
        return Mono.fromCallable(() -> doReserve(identity, estimatedUsage));
    }

    @Override
    public Mono<ReconciliationOutcome> reconcile(
            final ReservationToken token,
            final long expectedVersion,
            final Usage actualUsage,
            final boolean ambiguous) {
        Objects.requireNonNull(token, "token must not be null");
        return Mono.fromCallable(() -> doReconcile(token, expectedVersion, actualUsage, ambiguous));
    }

    @Override
    public Mono<ReconciliationOutcome> release(final ReservationToken token, final long expectedVersion) {
        Objects.requireNonNull(token, "token must not be null");
        return Mono.fromCallable(() -> doSettle(token, expectedVersion, new ReservationReleased(token)));
    }

    private BudgetReservation doReserve(final BudgetIdentity identity, final Usage estimatedUsage) {
        synchronized (lock) {
            final BucketKey bucket = BucketKey.of(identity);
            final BigDecimal alreadyReserved = reservedCostUsdByBucket.getOrDefault(bucket, BigDecimal.ZERO);
            final BigDecimal projected = alreadyReserved.add(estimatedUsage.costUsd());
            if (projected.compareTo(costCapUsdPerBucket) > 0) {
                throw new BudgetExceededException(identity, estimatedUsage);
            }
            final ReservationToken token = ReservationToken.generate();
            final BudgetReservation reservation = new BudgetReservation(token, identity, estimatedUsage, 0L);
            reservedCostUsdByBucket.put(bucket, projected);
            stateByToken.put(token, new ReservationState(reservation, bucket));
            return reservation;
        }
    }

    private ReconciliationOutcome doReconcile(
            final ReservationToken token, final long expectedVersion, final Usage actualUsage,
            final boolean ambiguous) {
        final ReconciliationOutcome candidate = ambiguous
                ? new AmbiguousOutcome(token, "provider outcome could not be determined")
                : new ActualUsageReconciled(
                        token, Objects.requireNonNull(actualUsage, "actualUsage must not be null"));
        return doSettle(token, expectedVersion, candidate);
    }

    private ReconciliationOutcome doSettle(
            final ReservationToken token, final long expectedVersion, final ReconciliationOutcome candidate) {
        synchronized (lock) {
            final ReservationState state = stateByToken.get(token);
            if (state == null) {
                throw new UnknownReservationException(token);
            }
            if (expectedVersion != state.reservation().version()) {
                throw new StaleReservationVersionException(token, expectedVersion, state.reservation().version());
            }
            final ReconciliationOutcome existing = state.settledOutcome();
            if (existing != null) {
                if (existing.equals(candidate)) {
                    return existing;
                }
                throw new DuplicateReconciliationException(token, existing);
            }
            adjustBucketOnSettlement(state, candidate);
            state.settle(candidate);
            return candidate;
        }
    }

    private void adjustBucketOnSettlement(final ReservationState state, final ReconciliationOutcome outcome) {
        final BigDecimal reservedAmount = state.reservation().estimatedUsage().costUsd();
        final BigDecimal actualAmount = settledAmountUsd(state, outcome);
        final BigDecimal delta = actualAmount.subtract(reservedAmount);
        reservedCostUsdByBucket.merge(state.bucket(), delta, BigDecimal::add);
    }

    private static BigDecimal settledAmountUsd(final ReservationState state, final ReconciliationOutcome outcome) {
        if (outcome instanceof ActualUsageReconciled actual) {
            return actual.actualUsage().costUsd();
        }
        if (outcome instanceof ReservationReleased) {
            return BigDecimal.ZERO;
        }
        // AmbiguousOutcome: keep the original estimate reserved until an operator resolves it.
        return state.reservation().estimatedUsage().costUsd();
    }

    private record BucketKey(String tenantId, String principalId, String budgetScope) {
        static BucketKey of(final BudgetIdentity identity) {
            return new BucketKey(identity.tenantId(), identity.principalId(), identity.budgetScope());
        }
    }

    private static final class ReservationState {

        private final BudgetReservation reservation;
        private final BucketKey bucket;
        private ReconciliationOutcome settledOutcome;

        ReservationState(final BudgetReservation reservation, final BucketKey bucket) {
            this.reservation = reservation;
            this.bucket = bucket;
        }

        BudgetReservation reservation() {
            return reservation;
        }

        BucketKey bucket() {
            return bucket;
        }

        ReconciliationOutcome settledOutcome() {
            return settledOutcome;
        }

        void settle(final ReconciliationOutcome outcome) {
            this.settledOutcome = outcome;
        }
    }
}
