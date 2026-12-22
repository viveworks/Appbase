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
import com.viveworks.appbase.ai.TokenUsage;

/**
 * The style-neutral real-world result a reservation reconciles from, exactly once, via
 * {@link BudgetLedger#reconcile}.
 *
 * <p>{@link Actual} charges the ledger for exactly the provider-reported usage. {@link Released}
 * returns the full estimate to the budget because the provider is known to have performed no
 * billable work. {@link Ambiguous} is deliberately conservative: when a governing layer cannot
 * tell whether the provider actually ran (for example, after a timeout), the full original
 * estimate stays charged rather than being optimistically released -- silently resolving an
 * unknown outcome into "it didn't happen" is exactly the failure mode this type exists to rule
 * out.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public sealed interface BudgetOutcome {

    /** Shared instance for every released reservation: it carries no state of its own. */
    BudgetOutcome RELEASED = new Released();

    /** Shared instance for every ambiguous reconciliation: it carries no state of its own. */
    BudgetOutcome AMBIGUOUS = new Ambiguous();

    /**
     * The units a reservation of {@code estimatedUnits} resolves to once this outcome is known:
     * {@link Actual#usage}'s real total for a completed call, the full {@code estimatedUnits} back
     * for a released reservation's zero, or the full {@code estimatedUnits} again, left charged,
     * for an outcome this type could not resolve either way.
     *
     * @param estimatedUnits the reservation's original estimate
     * @return the units {@link BudgetLedger#reconcile} should charge in place of the estimate
     */
    long chargedUnits(long estimatedUnits);

    /**
     * The provider ran and reported real usage.
     *
     * @param usage provider-reported token usage charged in full
     */
    record Actual(TokenUsage usage) implements BudgetOutcome {
        /** Validates that usage is present. */
        public Actual {
            if (usage == null) {
                throw new ChatValidationException("usage must not be null");
            }
        }

        @Override
        public long chargedUnits(final long estimatedUnits) {
            return usage.totalTokens();
        }
    }

    /**
     * The provider is known to have performed no billable work (for example, a request rejected
     * before reaching it, or an explicit cancellation); the estimate is returned in full.
     */
    record Released() implements BudgetOutcome {
        @Override
        public long chargedUnits(final long estimatedUnits) {
            return 0L;
        }
    }

    /**
     * Whether the provider performed billable work could not be determined. The estimate stays
     * charged rather than being released, so an unknown outcome is never treated as a free one.
     */
    record Ambiguous() implements BudgetOutcome {
        @Override
        public long chargedUnits(final long estimatedUnits) {
            return estimatedUnits;
        }
    }
}
