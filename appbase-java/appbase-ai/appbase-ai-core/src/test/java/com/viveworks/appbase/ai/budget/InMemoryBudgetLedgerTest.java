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

    @Test
    void reconcileWithUsageTotalingLongMaxValueSaturatesChargedWithoutWrappingAvailability() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(SCOPE, "req-1"), 10);

        ledger.reconcile(reservation, new BudgetOutcome.Actual(new TokenUsage(Long.MAX_VALUE, 0)));

        assertEquals(0, ledger.availableUnits(SCOPE),
                "a single Long.MAX_VALUE usage report must saturate the charge, never wrap " +
                        "around into a positive or misleadingly small availability");
    }

    @Test
    void reconcileOfMultipleSimultaneousReservationsOverflowingChargedSaturatesAndRefusesFurtherReservation() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 1_000);
        final BudgetReservation first = ledger.reserve(new BudgetKey(SCOPE, "req-1"), 100);
        final BudgetReservation second = ledger.reserve(new BudgetKey(SCOPE, "req-2"), 100);

        ledger.reconcile(first, new BudgetOutcome.Actual(new TokenUsage(Long.MAX_VALUE, 0)));
        ledger.reconcile(second, new BudgetOutcome.Actual(new TokenUsage(Long.MAX_VALUE, 0)));

        assertEquals(0, ledger.availableUnits(SCOPE),
                "two simultaneously active reservations whose combined actual usage overflows " +
                        "the internal accumulator must saturate as debt, not wrap into spare " +
                        "budget");

        final BudgetOverrunException overrun = assertThrows(BudgetOverrunException.class,
                () -> ledger.reserve(new BudgetKey(SCOPE, "req-3"), 1));
        assertEquals(0, overrun.availableUnits(),
                "a reserve attempt made right after an overflow-prone reconciliation must still " +
                        "be refused, never see reopened budget");
    }

    @Test
    void reconcileActualUsageGreaterThanItsOwnEstimateChargesTheHigherAmount() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(SCOPE, "req-1"), 10);

        ledger.reconcile(reservation, new BudgetOutcome.Actual(new TokenUsage(30, 20)));

        assertEquals(50, ledger.availableUnits(SCOPE),
                "actual usage of 50, well above the 10-unit estimate, must be the amount charged");
    }

    @Test
    void reconcileActualUsageGreaterThanScopeLimitClampsAvailableUnitsAtZeroNotNegative() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 20);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(SCOPE, "req-1"), 10);

        ledger.reconcile(reservation, new BudgetOutcome.Actual(new TokenUsage(30, 20)));

        assertEquals(0, ledger.availableUnits(SCOPE),
                "actual usage of 50 against a 20-unit limit must clamp the public availability " +
                        "at zero, never report a negative amount");
    }

    @Test
    void releaseAfterASeparateOverflowedReconciliationNeverExposesTheDiscardedDebtAsCapacity() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, Long.MAX_VALUE);
        final BudgetReservation first = ledger.reserve(new BudgetKey(SCOPE, "req-1"), 1);
        final BudgetReservation second = ledger.reserve(new BudgetKey(SCOPE, "req-2"), 1);

        ledger.reconcile(first, new BudgetOutcome.Actual(new TokenUsage(Long.MAX_VALUE, 0)));
        ledger.reconcile(second, BudgetOutcome.RELEASED);

        assertEquals(0, ledger.availableUnits(SCOPE),
                "releasing an unrelated 1-unit reservation must never recover capacity that an " +
                        "earlier reconciliation's own saturation discarded as real, unrecoverable " +
                        "debt -- the true combined charge here exceeds Long.MAX_VALUE regardless " +
                        "of the later release");
    }
}
