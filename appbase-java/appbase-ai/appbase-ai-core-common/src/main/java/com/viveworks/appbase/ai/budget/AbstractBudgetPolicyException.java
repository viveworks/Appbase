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

import java.io.Serial;

/**
 * A style-neutral {@link BudgetLedger} refused a reservation or reconciliation as a matter of policy. Unlike
 * {@link ChatValidationException}, this is never a malformed-argument problem; the argument
 * shapes are valid, and a ledger business rule is what refuses them.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public abstract sealed class AbstractBudgetPolicyException extends RuntimeException
        permits BudgetOverrunException, ConcurrentDuplicateCallException, DuplicateReservationException,
                StaleBudgetVersionException
{

    @Serial
    private static final long serialVersionUID = 1L;

    private final BudgetKey key;

    /**
     * Creates a policy refusal tied to the budget identity it was refused for.
     *
     * @param message non-sensitive policy detail
     * @param key budget identity the refusal applies to
     */
    protected AbstractBudgetPolicyException(final String message, final BudgetKey key) {
        super(message);
        if (key == null) {
            throw new ChatValidationException("key must not be null");
        }
        this.key = key;
    }

    /**
     * Returns the budget identity this refusal applies to.
     *
     * @return budget identity this refusal applies to
     */
    public final BudgetKey key() {
        return key;
    }
}
