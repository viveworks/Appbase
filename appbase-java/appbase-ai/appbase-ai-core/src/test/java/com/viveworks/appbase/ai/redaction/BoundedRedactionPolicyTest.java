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

package com.viveworks.appbase.ai.redaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.viveworks.appbase.ai.ChatValidationException;

import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** Seeded-PII/secret-corpus tests for {@link BoundedRedactionPolicy}. */
class BoundedRedactionPolicyTest {

    @Test
    void redactReturnsNullForNullInput() {
        assertNull(BoundedRedactionPolicy.withDefaultRules(1_000).redact(null));
    }

    @Test
    void defaultRulesRedactAnEmailAddress() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(1_000);
        final String redacted = policy.redact("contact me at jane.doe@example.com for details");
        assertFalse(redacted.contains("jane.doe@example.com"));
        assertTrue(redacted.contains("[REDACTED:EMAIL]"));
    }

    @Test
    void defaultRulesRedactABearerToken() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(1_000);
        final String redacted = policy.redact("Authorization: Bearer sk-live-abc123XYZ789secret");
        assertFalse(redacted.contains("sk-live-abc123XYZ789secret"));
        assertTrue(redacted.contains("[REDACTED:SECRET]"));
    }

    @Test
    void defaultRulesRedactASocialSecurityNumber() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(1_000);
        final String redacted = policy.redact("my ssn is 123-45-6789, please keep it safe");
        assertFalse(redacted.contains("123-45-6789"));
        assertTrue(redacted.contains("[REDACTED:SSN]"));
    }

    @Test
    void defaultRulesRedactACreditCardNumber() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(1_000);
        final String redacted = policy.redact("card number 4111 1111 1111 1111 expires soon");
        assertFalse(redacted.contains("4111 1111 1111 1111"));
        assertTrue(redacted.contains("[REDACTED:CARD]"));
    }

    @Test
    void defaultRulesRedactAPhoneNumber() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(1_000);
        final String redacted = policy.redact("call me back at 415-555-0199 tomorrow");
        assertFalse(redacted.contains("415-555-0199"));
        assertTrue(redacted.contains("[REDACTED:PHONE]"));
    }

    @Test
    void nonSensitiveTextPassesThroughUnchanged() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(1_000);
        assertEquals("the weather today is sunny and mild", policy.redact("the weather today is sunny and mild"));
    }

    @Test
    void inputOverTheBoundFailsClosedWithoutEverBeingScanned() {
        final RedactionPolicy policy = BoundedRedactionPolicy.withDefaultRules(10);
        final String secret = "jane.doe@example.com";
        assertEquals(BoundedRedactionPolicy.OVERSIZED_MARKER, policy.redact(secret));
    }

    @Test
    void aRuleThatFailsDuringMatchingFailsTheWholeInputClosed() {
        // A replacement referencing a capturing group the pattern does not have throws at match time,
        // not at construction, so this exercises the fail-closed catch path rather than a compile error.
        final RedactionRule brokenRule = new RedactionRule("broken", Pattern.compile("secret"), "$9");
        final RedactionPolicy policy = new BoundedRedactionPolicy(List.of(brokenRule), 1_000);
        assertEquals(BoundedRedactionPolicy.RULE_FAILURE_MARKER, policy.redact("this has a secret in it"));
    }

    @Test
    void constructorRejectsANonPositiveMaxInputLength() {
        assertThrows(ChatValidationException.class, () -> new BoundedRedactionPolicy(List.of(), 0));
    }
}
