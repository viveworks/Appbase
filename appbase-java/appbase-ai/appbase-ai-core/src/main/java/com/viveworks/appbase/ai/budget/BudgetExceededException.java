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
 * A {@link BudgetLedger#reserve} call was refused because the estimated usage would exceed the
 * {@link BudgetIdentity}'s remaining budget. No provider I/O is ever attempted for a refused
 * reservation.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class BudgetExceededException extends BudgetPolicyException {

    private final BudgetIdentity identity;
    private final Usage estimatedUsage;

    public BudgetExceededException(final BudgetIdentity identity, final Usage estimatedUsage) {
        super("budget exceeded for " + Objects.requireNonNull(identity, "identity must not be null")
                + " estimating " + Objects.requireNonNull(estimatedUsage, "estimatedUsage must not be null"));
        this.identity = identity;
        this.estimatedUsage = estimatedUsage;
    }

    public BudgetIdentity identity() {
        return identity;
    }

    public Usage estimatedUsage() {
        return estimatedUsage;
    }
}
