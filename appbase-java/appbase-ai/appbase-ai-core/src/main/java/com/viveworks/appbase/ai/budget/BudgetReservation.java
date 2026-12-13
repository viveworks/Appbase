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

/**
 * Immutable receipt returned by {@link BudgetLedger#reserve}. Callers must present this exact
 * instance back to {@link BudgetLedger#reconcile} unchanged; its {@code version} is the ledger's
 * optimistic-concurrency token, and is what makes a stale or duplicate reconciliation attempt
 * fail instead of silently double-applying.
 *
 * @author Navaneeth Mysore G
 * @param key budget identity this reservation was authorized against
 * @param reservationId ledger-assigned reservation identifier
 * @param estimatedUnits non-negative units reserved ahead of provider I/O
 * @param version ledger-assigned optimistic-concurrency token at the time of this reservation
 * @since 2.0.0
 */
public record BudgetReservation(BudgetKey key, String reservationId, long estimatedUnits, long version) {

    /** Validates every field. */
    public BudgetReservation {
        if (key == null) {
            throw new ChatValidationException("key must not be null");
        }
        if (reservationId == null || reservationId.isBlank()) {
            throw new ChatValidationException("reservationId must not be null or blank");
        }
        if (estimatedUnits < 0) {
            throw new ChatValidationException("estimatedUnits must not be negative");
        }
        if (version < 0) {
            throw new ChatValidationException("version must not be negative");
        }
    }
}
