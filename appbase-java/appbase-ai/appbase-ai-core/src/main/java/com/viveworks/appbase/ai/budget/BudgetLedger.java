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

import com.viveworks.appbase.ai.Usage;

import reactor.core.publisher.Mono;

/**
 * The pluggable budget authorization and reconciliation seam {@link BudgetingChatModel} drives.
 *
 * <p>The call order a {@code BudgetingChatModel} enforces is fixed: {@link #reserve} before any
 * provider I/O, then exactly one of {@link #reconcile} (the call produced usage, actual or ambiguous)
 * or {@link #release} (the call never reached the provider). A reservation is settled exactly once;
 * reconciling or releasing an already-settled token with the same outcome is idempotent, and with a
 * conflicting outcome is a {@link DuplicateReconciliationException}.
 *
 * <p>The shipped {@link InMemoryBudgetLedger} is a deterministic, single-process, local/test adapter.
 * {@link BudgetReservation#version()} is this interface's optimistic-concurrency seam for a future
 * durable/distributed implementation; no caller-visible change is needed to add one.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public interface BudgetLedger {

    /**
     * Atomically reserves {@code estimatedUsage} against {@code identity}, before any provider I/O.
     *
     * @param identity       who and what the call is for
     * @param estimatedUsage the usage estimated for the call, before it is made
     * @return a {@link Mono} that emits the new {@link BudgetReservation}, or errors with a
     *         {@link BudgetExceededException} if granting it would exceed the identity's remaining budget;
     *         a refused reservation performs no provider I/O
     */
    Mono<BudgetReservation> reserve(final BudgetIdentity identity, final Usage estimatedUsage);

    /**
     * Settles a reservation with the usage a completed (or partially completed, or ambiguously
     * completed) provider call actually produced, exactly once.
     *
     * @param token           the reservation being settled
     * @param expectedVersion the {@link BudgetReservation#version()} the caller observed at reservation
     *                       time
     * @param actualUsage     the measured usage to reconcile, or {@code null} if the outcome is ambiguous
     * @param ambiguous       {@code true} if the provider's own outcome could not be determined; when
     *                       {@code true}, {@code actualUsage} is ignored and the result is an
     *                       {@link AmbiguousOutcome}
     * @return a {@link Mono} that emits the {@link ReconciliationOutcome}, or errors with an
     *         {@link UnknownReservationException}, a {@link DuplicateReconciliationException}, or a
     *         {@link StaleReservationVersionException}
     */
    Mono<ReconciliationOutcome> reconcile(
            final ReservationToken token,
            final long expectedVersion,
            final Usage actualUsage,
            final boolean ambiguous);

    /**
     * Releases a reservation that never reached a provider call (a validation failure or a
     * cancellation before provider I/O began): zero usage is recorded.
     *
     * @param token           the reservation being released
     * @param expectedVersion the {@link BudgetReservation#version()} the caller observed at reservation
     *                       time
     * @return a {@link Mono} that emits a {@link ReservationReleased} outcome, or errors with an
     *         {@link UnknownReservationException}, a {@link DuplicateReconciliationException}, or a
     *         {@link StaleReservationVersionException}
     */
    Mono<ReconciliationOutcome> release(final ReservationToken token, final long expectedVersion);
}
