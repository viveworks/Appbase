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

import java.util.Objects;

/**
 * A {@link BudgetLedger#reconcile}/{@link BudgetLedger#release} call named a {@link BudgetReservation}
 * version older than the one the ledger currently holds: the optimistic-concurrency seam
 * {@link BudgetReservation#version()} exists for, surfaced now even though today's in-memory adapter
 * is single-writer, so a later distributed ledger needs no caller-visible change.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class StaleReservationVersionException extends BudgetPolicyException {

    private final ReservationToken token;
    private final long expectedVersion;
    private final long actualVersion;

    public StaleReservationVersionException(
            final ReservationToken token, final long expectedVersion, final long actualVersion) {
        super("stale version for " + Objects.requireNonNull(token, "token must not be null")
                + ": expected " + expectedVersion + " but the ledger holds " + actualVersion);
        this.token = token;
        this.expectedVersion = expectedVersion;
        this.actualVersion = actualVersion;
    }

    public ReservationToken token() {
        return token;
    }

    public long expectedVersion() {
        return expectedVersion;
    }

    public long actualVersion() {
        return actualVersion;
    }
}
