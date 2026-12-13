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

import java.util.Objects;

/**
 * Who a {@link BudgetReservation} is reserved against, and which call it is for: the owner-decided
 * composite key a {@link BudgetLedger} authorizes and reconciles by.
 *
 * @param tenantId    the tenant the call is billed to
 * @param principalId the authenticated caller within that tenant
 * @param budgetScope the budget bucket within the tenant/principal pair (e.g. a project or feature)
 * @param requestId   a caller- or governance-layer-assigned identifier unique to one call; reconciling
 *                    the same {@link BudgetIdentity} twice with the same {@code requestId} is the
 *                    idempotency key a ledger uses to detect a duplicate
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record BudgetIdentity(String tenantId, String principalId, String budgetScope, String requestId) {

    /** The maximum length, in characters, of any single component. */
    public static final int MAX_COMPONENT_LENGTH = 256;

    public BudgetIdentity {
        requireBounded("tenantId", tenantId);
        requireBounded("principalId", principalId);
        requireBounded("budgetScope", budgetScope);
        requireBounded("requestId", requestId);
    }

    private static void requireBounded(final String field, final String value) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new ChatValidationException(field, "must not be blank");
        }
        if (value.length() > MAX_COMPONENT_LENGTH) {
            throw new ChatValidationException(field, "must not exceed " + MAX_COMPONENT_LENGTH + " characters");
        }
    }
}
