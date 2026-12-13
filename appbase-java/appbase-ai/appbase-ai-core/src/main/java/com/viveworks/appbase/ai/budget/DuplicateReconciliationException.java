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
 * A {@link BudgetLedger#reconcile} call named an already-settled token with an outcome that
 * disagrees with the one already recorded. Reconciling the same token with the <em>same</em> outcome
 * again is idempotent and returns the original {@link ReconciliationOutcome} without error; only a
 * conflicting second outcome reaches this exception, so a reservation is never settled twice.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class DuplicateReconciliationException extends BudgetPolicyException {

    private final ReservationToken token;
    private final ReconciliationOutcome existingOutcome;

    public DuplicateReconciliationException(
            final ReservationToken token, final ReconciliationOutcome existingOutcome) {
        super("reservation " + Objects.requireNonNull(token, "token must not be null")
                + " is already settled as " + Objects.requireNonNull(existingOutcome,
                        "existingOutcome must not be null"));
        this.token = token;
        this.existingOutcome = existingOutcome;
    }

    public ReservationToken token() {
        return token;
    }

    public ReconciliationOutcome existingOutcome() {
        return existingOutcome;
    }
}
