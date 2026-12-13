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

import java.util.Objects;

/**
 * The result of a successful {@link BudgetLedger#reserve} call: an estimated usage held against a
 * {@link BudgetIdentity}, pending reconciliation to actual usage.
 *
 * @param token           the opaque handle {@link BudgetLedger#reconcile} and {@link BudgetLedger#release}
 *                        take back
 * @param identity        who and what this reservation is held against
 * @param estimatedUsage  the usage estimated and reserved before any provider I/O
 * @param version         an optimistic-concurrency version; a ledger that later supports distributed
 *                        storage increments this on every mutation and rejects a reconcile/release
 *                        carrying a stale one, without this record itself needing to change
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record BudgetReservation(
        ReservationToken token, BudgetIdentity identity, Usage estimatedUsage, long version) {

    public BudgetReservation {
        Objects.requireNonNull(token, "token must not be null");
        Objects.requireNonNull(identity, "identity must not be null");
        Objects.requireNonNull(estimatedUsage, "estimatedUsage must not be null");
    }
}
