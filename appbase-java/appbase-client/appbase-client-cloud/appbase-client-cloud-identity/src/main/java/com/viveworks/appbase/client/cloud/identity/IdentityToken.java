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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.function.Function;

/**
 * Opaque bearer boundary. It deliberately has no value getter, value equality, or value-derived
 * hash code; diagnostics always render a fixed redaction. Provider implementations may access
 * the bearer only inside the bounded callback passed to {@link #useBearer(Function)}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class IdentityToken {

    /** Maximum bearer size accepted at the public boundary. */
    public static final int MAX_BEARER_LENGTH = 16384;

    private final String bearer;
    private final byte[] fingerprint;

    public IdentityToken(final String bearer) {
        if (bearer == null || bearer.isBlank() || bearer.length() > MAX_BEARER_LENGTH) {
            throw new IllegalArgumentException(
                    "bearer must be non-blank and at most " + MAX_BEARER_LENGTH + " characters");
        }
        this.bearer = bearer;
        this.fingerprint = sha256(bearer);
    }

    /**
     * Uses the raw bearer without making it a field of another public model. Callers must not
     * retain it, include it in failures, or attach it to metrics, logs, or traces.
     *
     * @param operation bounded provider operation
     * @param <T> operation result type
     * @return the operation result
     */
    public <T> T useBearer(final Function<String, T> operation) {
        return Objects.requireNonNull(operation, "operation").apply(bearer);
    }

    byte[] fingerprint() {
        return fingerprint.clone();
    }

    @Override
    public String toString() {
        return "IdentityToken{bearer=<redacted>}";
    }

    private static byte[] sha256(final String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }
}
