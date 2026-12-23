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

import java.io.Serial;

/**
 * A style-neutral reservation was refused because its estimate exceeds the remaining budget in its scope.
 * Thrown before any provider I/O: refusing here must leave the ledger, and every other scope,
 * completely unchanged.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BudgetOverrunException extends AbstractBudgetPolicyException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final long estimatedUnits;
    private final long availableUnits;

    /**
     * Creates an overrun refusal.
     *
     * @param key budget identity the refusal applies to
     * @param estimatedUnits units the caller requested
     * @param availableUnits units actually remaining in scope at refusal time
     */
    public BudgetOverrunException(final BudgetKey key, final long estimatedUnits,
                                  final long availableUnits)
    {
        super("requested " + estimatedUnits + " units exceeds the " + availableUnits +
                " units remaining in scope", key);
        this.estimatedUnits = estimatedUnits;
        this.availableUnits = availableUnits;
    }

    /**
     * Returns the units the caller requested.
     *
     * @return units the caller requested
     */
    public long estimatedUnits() {
        return estimatedUnits;
    }

    /**
     * Returns the units actually remaining in scope at refusal time.
     *
     * @return units actually remaining in scope at refusal time
     */
    public long availableUnits() {
        return availableUnits;
    }
}
