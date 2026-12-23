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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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

    @Test
    void budgetScopeRejectsOverLongOrControlCharacterComponents() {
        final String maxLength = "a".repeat(128);
        assertDoesNotThrow(() -> new BudgetScope(maxLength, "p", "s"));

        final String overLength = "a".repeat(129);
        assertThrows(ChatValidationException.class, () -> new BudgetScope(overLength, "p", "s"));
        assertThrows(ChatValidationException.class, () -> new BudgetScope("t", overLength, "s"));
        assertThrows(ChatValidationException.class, () -> new BudgetScope("t", "p", overLength));

        assertThrows(ChatValidationException.class, () -> new BudgetScope("t" + (char) 7, "p", "s"),
                "a control character must be refused even though the field is not blank");
        assertThrows(ChatValidationException.class, () -> new BudgetScope("t\nwith-newline", "p", "s"));
    }

    @Test
    void budgetKeyRejectsOverLongOrControlCharacterRequestId() {
        final String maxLength = "r".repeat(128);
        assertDoesNotThrow(() -> new BudgetKey(SCOPE, maxLength));

        final String overLength = "r".repeat(129);
        assertThrows(ChatValidationException.class, () -> new BudgetKey(SCOPE, overLength));
        assertThrows(ChatValidationException.class, () -> new BudgetKey(SCOPE, "req" + (char) 0 + "-1"),
                "an embedded NUL byte must be refused even though the field is not blank");
    }

    @Test
    void budgetReservationRejectsOverLongOrControlCharacterReservationId() {
        final String maxLength = "i".repeat(128);
        assertDoesNotThrow(() -> new BudgetReservation(KEY, maxLength, 1, 1));

        final String overLength = "i".repeat(129);
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(KEY, overLength, 1, 1));
        assertThrows(ChatValidationException.class,
                () -> new BudgetReservation(KEY, "id\twith-tab", 1, 1),
                "an embedded tab must be refused even though the field is not blank -- a caller " +
                        "could otherwise hand-construct a reservation with a malformed id");
    }

    @Test
    void budgetIdentifiersAllowEmbeddedWhitespaceAndNeverTrimOrCaseFold() {
        final BudgetKey spaced = new BudgetKey(SCOPE, "req with spaces");
        assertEquals("req with spaces", spaced.requestId(),
                "an embedded, non-control space character is a valid identifier character");

        final BudgetKey padded = new BudgetKey(SCOPE, " req-1 ");
        final BudgetKey trimmed = new BudgetKey(SCOPE, "req-1");
        assertEquals(" req-1 ", padded.requestId());
        assertNotEquals(padded, trimmed,
                "surrounding whitespace must not be trimmed away into the same identity");

        final BudgetKey upper = new BudgetKey(SCOPE, "REQ-1");
        final BudgetKey lower = new BudgetKey(SCOPE, "req-1");
        assertNotEquals(upper, lower, "case must not be folded into the same identity");
    }

    @Test
    void budgetIdentifiersRejectUnicodeFormatAndBidiOverrideCharacters() {
        assertThrows(ChatValidationException.class,
                () -> new BudgetKey(SCOPE, "req-1​"),
                "a zero-width space (Unicode format character) must be refused even though the " +
                        "field is not blank and contains no ISO control character");
        assertThrows(ChatValidationException.class,
                () -> new BudgetKey(SCOPE, "req-1‮-reversed"),
                "a right-to-left override must be refused -- it could make a displayed or " +
                        "logged identifier render as something other than what it actually is");
        assertThrows(ChatValidationException.class,
                () -> new BudgetScope("t‎", "p", "s"),
                "a left-to-right mark must be refused the same way as any other Unicode format " +
                        "character, not just explicit bidi overrides");
    }
}
