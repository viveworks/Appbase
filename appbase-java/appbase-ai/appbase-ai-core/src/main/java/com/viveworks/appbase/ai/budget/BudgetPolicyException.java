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
 * The root of the {@link BudgetLedger} policy-error hierarchy: a reservation, reconciliation, or
 * release was refused for a reason specific to budget governance, as opposed to a structural request
 * defect ({@code ChatValidationException}) or a provider failure ({@code ChatProviderException}).
 * Sealed so callers can switch exhaustively over the four cases.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public sealed abstract class BudgetPolicyException extends RuntimeException
        permits BudgetExceededException,
                StaleReservationVersionException,
                DuplicateReconciliationException,
                UnknownReservationException {

    protected BudgetPolicyException(final String message) {
        super(message);
    }
}
