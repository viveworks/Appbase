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

package com.viveworks.appbase.client.cloud.identity;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable subject plus the normalized claim projection explicitly allowed by policy.
 *
 * @author Navaneeth Mysore G
 */
public final class ValidatedIdentity {

    /** Maximum normalized claim value length retained by the neutral model. */
    public static final int MAX_CLAIM_VALUE_LENGTH = 4096;

    private final String subject;
    private final Map<String, String> claims;

    public ValidatedIdentity(final String subject, final Map<String, String> claims) {
        this.subject = requireBoundedValue(subject, "subject");
        if (claims == null) {
            throw new IllegalArgumentException("claims must not be null");
        }
        final Map<String, String> normalized = new LinkedHashMap<>();
        claims.forEach((name, value) -> normalized.put(
                SafeIdentifiers.require(name, "claimName"), requireBoundedValue(value, "claimValue")));
        this.claims = Collections.unmodifiableMap(normalized);
    }

    public String getSubject() {
        return subject;
    }

    public Map<String, String> getClaims() {
        return claims;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ValidatedIdentity)) {
            return false;
        }
        final ValidatedIdentity that = (ValidatedIdentity) o;
        return subject.equals(that.subject) && claims.equals(that.claims);
    }

    @Override
    public int hashCode() {
        return Objects.hash(subject, claims);
    }

    @Override
    public String toString() {
        return "ValidatedIdentity{subject=<redacted>, claimNames=" + claims.keySet() + '}';
    }

    private static String requireBoundedValue(final String value, final String argumentName) {
        if (value == null || value.isBlank() || value.length() > MAX_CLAIM_VALUE_LENGTH ||
                value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException(
                    argumentName + " must be non-blank, bounded, and free of control characters");
        }
        return value;
    }
}
