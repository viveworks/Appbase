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
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BudgetModelsTest {

    private static final BudgetScope SCOPE = new BudgetScope("tenant-1", "principal-1", "chat");
    private static final BudgetKey KEY = new BudgetKey(SCOPE, "req-1");

    @Test
    void budgetScopeRejectsNullOrBlankComponents() {
        assertThrows(ChatValidationException.class, () -> new BudgetScope(null, "p", "s"));
        assertThrows(ChatValidationException.class, () -> new BudgetScope(" ", "p", "s"));
        assertThrows(ChatValidationException.class, () -> new BudgetScope("t", null, "s"));
        assertThrows(ChatValidationException.class, () -> new BudgetScope("t", "p", " "));
    }

    @Test
    void budgetKeyRejectsNullScopeOrBlankRequestId() {
        assertThrows(ChatValidationException.class, () -> new BudgetKey(null, "req-1"));
        assertThrows(ChatValidationException.class, () -> new BudgetKey(SCOPE, null));
        assertThrows(ChatValidationException.class, () -> new BudgetKey(SCOPE, " "));
    }

    @Test
    void budgetReservationRejectsInvalidFields() {
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(null, "id", 1, 1));
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(KEY, null, 1, 1));
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(KEY, " ", 1, 1));
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(KEY, "id", -1, 1));
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(KEY, "id", 1, -1));
    }

    @Test
    void budgetOutcomeActualRejectsNullUsage() {
        assertThrows(ChatValidationException.class, () -> new BudgetOutcome.Actual(null));
    }

    @Test
    void budgetOutcomeActualExposesSuppliedUsage() {
        final TokenUsage usage = new TokenUsage(3, 5);
        final BudgetOutcome.Actual actual = new BudgetOutcome.Actual(usage);
        assertEquals(usage, actual.usage());
    }

    @Test
    void sharedReleasedAndAmbiguousInstancesCarryNoState() {
        assertEquals(new BudgetOutcome.Released(), BudgetOutcome.RELEASED);
        assertEquals(new BudgetOutcome.Ambiguous(), BudgetOutcome.AMBIGUOUS);
    }

    @Test
    void budgetPolicyExceptionsRejectNullKey() {
        assertThrows(ChatValidationException.class,
                () -> new BudgetOverrunException(null, 1, 1));
        assertThrows(ChatValidationException.class,
                () -> new DuplicateReservationException(null));
        assertThrows(ChatValidationException.class,
                () -> new StaleBudgetVersionException(null));
    }

    @Test
    void budgetOverrunExceptionExposesRequestedAndAvailableUnits() {
        final BudgetOverrunException overrun = new BudgetOverrunException(KEY, 50, 10);
        assertEquals(KEY, overrun.key());
        assertEquals(50, overrun.estimatedUnits());
        assertEquals(10, overrun.availableUnits());
    }
}
