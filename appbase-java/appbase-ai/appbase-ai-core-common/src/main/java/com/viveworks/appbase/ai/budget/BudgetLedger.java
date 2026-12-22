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

/**
 * Style-neutral atomic budget authorization and single reconciliation contract. Implementations must estimate
 * and reserve strictly before any provider I/O, and must reconcile each reservation exactly once
 * from its real outcome -- actual usage, a release, or an ambiguous result -- keyed by the
 * reservation's tenant/principal + scope + request identity.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface BudgetLedger {

    /**
     * Atomically authorizes {@code estimatedUnits} against {@code key}'s scope ahead of any
     * provider I/O. A repeated call for a {@code key} whose reservation is still active returns
     * that same reservation unchanged, without reserving additional units; a repeated call for a
     * {@code key} that was already reconciled is refused with {@link DuplicateReservationException}.
     *
     * @param key budget identity to reserve against
     * @param estimatedUnits non-negative units to reserve
     * @return the authorized reservation
     * @throws BudgetOverrunException when the scope has insufficient remaining budget
     * @throws DuplicateReservationException when {@code key} was already reconciled
     */
    BudgetReservation reserve(BudgetKey key, long estimatedUnits);

    /**
     * Applies {@code outcome} to {@code reservation} exactly once. A second attempt against the
     * same reservation, with any outcome, is refused rather than silently reapplied.
     *
     * @param reservation reservation returned by a prior {@link #reserve}
     * @param outcome the reservation's real, terminal outcome
     * @throws StaleBudgetVersionException when the reservation was already reconciled, or is
     *     otherwise not the ledger's current record for its key
     */
    void reconcile(BudgetReservation reservation, BudgetOutcome outcome);

    /**
     * Returns the units currently available for new reservations in {@code scope}.
     *
     * @param scope scope to inspect
     * @return non-negative units currently available for new reservations; zero when the scope
     *     is unknown to this ledger
     */
    long availableUnits(BudgetScope scope);
}
