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

package com.viveworks.appbase.client.cloud.core;

import java.util.regex.Pattern;

/**
 * The one bounded, narrow-charset identifier shape every short, caller-supplied name in
 * {@code appbase-client-cloud-*} is held to (round-3 review follow-up): {@code op} (an
 * operation-name literal, e.g. {@code "put"}), {@code concern} ({@link
 * com.viveworks.appbase.client.cloud.core.naming.CloudClientNames#label}'s metric/trace-name
 * fragment), and {@code tenantId}/{@code referenceId} ({@link
 * com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference}) all used the
 * same pattern independently before this type existed; consolidated here so the bound and its
 * one honest caveat are documented and tested in exactly one place.
 *
 * <p>This is a secret-safe/low-cardinality IDENTIFIER contract, not a secret-detection one: it
 * cannot prove a value is never a credential (no pattern check can), but it does reject the
 * shapes a real secret value overwhelmingly has in practice -- base64/hex blobs carrying
 * {@code +}, {@code /}, {@code =}, whitespace, or run well past 128 characters -- while still
 * accepting every short literal/identifier a real call site actually needs. The charset excludes
 * {@code ':'} and {@code '|'} by construction, which is also what lets a delimiter-joined label
 * built from several of these values never collide across two different value tuples.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class SafeIdentifiers {

    /**
     * Starts with a letter or digit, then up to 127 more of letter/digit/{@code .}/{@code _}/
     * {@code -}, 128 characters total at most.
     */
    public static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");

    private SafeIdentifiers() {
    }

    /**
     * Validates {@code value} against {@link #SAFE_IDENTIFIER}. The rejection message never
     * echoes {@code value} itself, on purpose -- a value worth rejecting is a value not worth
     * risking in a log line.
     *
     * <p>{@code argumentName} is held to the same bound (EA-Super ruling on the PR #56 held
     * security class, item 2: Agent:208 found {@code argumentName} itself was unvalidated) --
     * every real call site already passes a short literal like {@code "op"} or {@code "concern"},
     * so this closes a real gap without narrowing anything a real caller needs, and it rules out
     * {@code argumentName} itself ever being the unbounded value that reaches the exception
     * message.
     *
     * @param value the candidate identifier
     * @param argumentName the argument's name, for the exception message only
     * @return {@code value}, unchanged, if it passes
     * @throws IllegalArgumentException if {@code value} or {@code argumentName} is {@code null} or
     *         does not match {@link #SAFE_IDENTIFIER}
     */
    public static String require(final String value, final String argumentName) {
        if (argumentName == null || !SAFE_IDENTIFIER.matcher(argumentName).matches()) {
            throw new IllegalArgumentException(
                    "argumentName must match " + SAFE_IDENTIFIER.pattern() + " (bounded, narrow-charset identifier)");
        }
        if (value == null || !SAFE_IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    argumentName + " must match " + SAFE_IDENTIFIER.pattern() + " (bounded, narrow-charset identifier, " +
                            "not a secret value): rejected the supplied value");
        }
        return value;
    }
}
