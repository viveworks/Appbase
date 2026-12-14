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

/**
 * Bounded, trust-boundary identifier discipline shared by every caller-controlled identity field
 * in this package: {@link BudgetScope}'s tenant/principal/scope, {@link BudgetKey}'s request id,
 * and {@link BudgetReservation}'s reservation id. These values become long-lived concurrent-map
 * keys and appear verbatim in policy-exception payloads, so a merely-nonblank check is not enough
 * at this trust boundary.
 *
 * <p>Mirrors the bounded-identifier convention {@code com.viveworks.appbase.ai.ChatRequest}
 * already enforces on its own identifiers, down to the same 128-character bound, rather than
 * reusing it directly: that convention's {@code ChatLimits} helper is package-private to
 * {@code com.viveworks.appbase.ai} and intentionally outside this module's public surface. This
 * package additionally rejects ASCII control characters, since budget identity fields sit at a
 * security-sensitive boundary -- concurrent-map keys and exception payloads -- that the
 * provider-facing identifiers {@code ChatLimits} guards do not need to defend against. Neither
 * convention trims or case-folds: two values differing only in case or surrounding whitespace are
 * distinct identities here, never canonicalized into the same one.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class BudgetIdentifiers {

    static final int MAX_IDENTIFIER_LENGTH = 128;

    private BudgetIdentifiers() {
    }

    /**
     * Validates a caller-controlled identity field against this package's bounded-identifier
     * contract: present, non-blank, no more than {@link #MAX_IDENTIFIER_LENGTH} characters, and
     * free of ASCII control characters.
     *
     * @param value candidate identifier value
     * @param field field name reported in a failure
     * @return the validated value, unchanged
     */
    static String requireIdentifier(final String value, final String field) {
        if (value == null || value.isBlank() || value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new ChatValidationException(field + " must contain 1 to " +
                    MAX_IDENTIFIER_LENGTH + " non-blank characters");
        }
        for (int index = 0; index < value.length(); index++) {
            if (Character.isISOControl(value.charAt(index))) {
                throw new ChatValidationException(field + " must not contain control characters");
            }
        }
        return value;
    }
}
