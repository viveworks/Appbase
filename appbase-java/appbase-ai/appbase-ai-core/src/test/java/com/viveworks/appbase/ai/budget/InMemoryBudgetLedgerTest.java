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
import com.viveworks.appbase.ai.budget.testing.BudgetLedgerConformance;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InMemoryBudgetLedgerTest {

    private static final BudgetScope SCOPE = new BudgetScope("tenant-1", "principal-1", "chat");
    private static final BudgetScope OTHER_SCOPE = new BudgetScope("tenant-1", "principal-1", "other");

    @Test
    void sharedLedgerContractSuitePasses() {
        BudgetLedgerConformance.verify(InMemoryBudgetLedger::withLimit);
    }

    @Test
    void unknownScopeIsRefusedAsOverrunWithoutMutatingLedger() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final BudgetOverrunException overrun = assertThrows(BudgetOverrunException.class,
                () -> ledger.reserve(new BudgetKey(OTHER_SCOPE, "req-1"), 10));
        assertEquals(10, overrun.estimatedUnits());
        assertEquals(0, overrun.availableUnits());
        assertEquals(100, ledger.availableUnits(SCOPE));
        assertEquals(0, ledger.availableUnits(OTHER_SCOPE));
    }

    @Test
    void reconcileAgainstUnknownScopeIsStale() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final BudgetReservation phantom = new BudgetReservation(new BudgetKey(OTHER_SCOPE, "req-1"),
                "phantom", 10, 1);
        assertThrows(StaleBudgetVersionException.class,
                () -> ledger.reconcile(phantom, BudgetOutcome.RELEASED));
    }

    @Test
    void constructorRejectsNullOrInvalidLimits() {
        assertThrows(ChatValidationException.class, () -> new InMemoryBudgetLedger(null));
        assertThrows(ChatValidationException.class,
                () -> new InMemoryBudgetLedger(Map.of(SCOPE, -1L)));
        assertThrows(ChatValidationException.class, () -> InMemoryBudgetLedger.withLimit(null, 10));
    }

    @Test
    void reserveRejectsNullKeyOrNegativeEstimate() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        assertThrows(ChatValidationException.class, () -> ledger.reserve(null, 10));
        assertThrows(ChatValidationException.class,
                () -> ledger.reserve(new BudgetKey(SCOPE, "req-1"), -1));
    }

    @Test
    void reconcileRejectsNullReservationOrOutcome() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(SCOPE, "req-1"), 10);
        assertThrows(ChatValidationException.class, () -> ledger.reconcile(null, BudgetOutcome.RELEASED));
        assertThrows(ChatValidationException.class, () -> ledger.reconcile(reservation, null));
    }

    @Test
    void availableUnitsRejectsNullScope() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        assertThrows(ChatValidationException.class, () -> ledger.availableUnits(null));
    }
}
