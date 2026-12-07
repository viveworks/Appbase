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

package com.viveworks.appbase.solutions.auditledger;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
class LedgerScopeTest {
    @Test
    void sameTenantAndLedgerAreEqualAndInterchangeable() {
        final LedgerScope first = LedgerScope.of("tenant-a", "ledger-1");
        final LedgerScope second = LedgerScope.of("tenant-a", "ledger-1");

        Assertions.assertEquals(first, second);
        Assertions.assertEquals(first.hashCode(), second.hashCode());
    }

    @Test
    void differentTenantIsNeverEqualEvenWithTheSameLedgerId() {
        final LedgerScope tenantA = LedgerScope.of("tenant-a", "ledger-1");
        final LedgerScope tenantB = LedgerScope.of("tenant-b", "ledger-1");

        Assertions.assertNotEquals(tenantA, tenantB);
    }

    @Test
    void differentLedgerIsNeverEqualEvenWithTheSameTenantId() {
        final LedgerScope ledger1 = LedgerScope.of("tenant-a", "ledger-1");
        final LedgerScope ledger2 = LedgerScope.of("tenant-a", "ledger-2");

        Assertions.assertNotEquals(ledger1, ledger2);
    }

    @Test
    void nullTenantIdIsRejected() {
        Assertions.assertThrows(NullPointerException.class, () -> LedgerScope.of(null, "ledger-1"));
    }

    @Test
    void nullLedgerIdIsRejected() {
        Assertions.assertThrows(NullPointerException.class, () -> LedgerScope.of("tenant-a", null));
    }

    @Test
    void blankTenantIdIsRejected() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> LedgerScope.of("   ", "ledger-1"));
    }

    @Test
    void blankLedgerIdIsRejected() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> LedgerScope.of("tenant-a", "   "));
    }

    @Test
    void emptyTenantIdIsRejected() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> LedgerScope.of("", "ledger-1"));
    }

    @Test
    void oversizedTenantIdIsRejected() {
        final String tooLong = "t".repeat(LedgerScope.MAX_IDENTIFIER_LENGTH + 1);

        Assertions.assertThrows(IllegalArgumentException.class, () -> LedgerScope.of(tooLong, "ledger-1"));
    }

    @Test
    void oversizedLedgerIdIsRejected() {
        final String tooLong = "l".repeat(LedgerScope.MAX_IDENTIFIER_LENGTH + 1);

        Assertions.assertThrows(IllegalArgumentException.class, () -> LedgerScope.of("tenant-a", tooLong));
    }

    @Test
    void identifierAtExactlyTheLengthLimitIsAccepted() {
        final String atLimit = "t".repeat(LedgerScope.MAX_IDENTIFIER_LENGTH);

        Assertions.assertDoesNotThrow(() -> LedgerScope.of(atLimit, atLimit));
    }

    @Test
    void accessorsReturnTheConstructedIdentifiers() {
        final LedgerScope scope = LedgerScope.of("tenant-a", "ledger-1");

        Assertions.assertEquals("tenant-a", scope.tenantId());
        Assertions.assertEquals("ledger-1", scope.ledgerId());
    }
}
