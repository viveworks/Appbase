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

package com.viveworks.appbase.dataeng.erasure;

import java.time.Instant;
import java.util.Objects;

/**
 * Sanitized, authenticity-bearing reference to evidence stored by its owning system.
 *
 * @author Navaneeth Mysore G
 * @param kind evidence source category
 * @param reference opaque sanitized reference
 * @param authenticated whether authenticity has been verified
 * @param observedAt evidence observation time
 * @param expiresAt evidence expiry time, or null when the source does not expire
 * @since 2.0.0
 */
public record ErasureEvidenceReference(
        ErasureEvidenceKind kind,
        String reference,
        boolean authenticated,
        Instant observedAt,
        Instant expiresAt)
{
    public ErasureEvidenceReference {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(observedAt, "observedAt");
        if (reference.isBlank()) {
            throw new IllegalArgumentException("reference must not be blank");
        }
        if (expiresAt != null && expiresAt.isBefore(observedAt)) {
            throw new IllegalArgumentException("expiresAt cannot precede observedAt");
        }
    }

    /**
     * Returns whether the evidence is authenticated and unexpired at a given time.
     *
     * @param now comparison time
     * @return true only for authenticated, live evidence
     */
    public boolean isUsableAt(final Instant now) {
        Objects.requireNonNull(now, "now");
        return authenticated && (expiresAt == null || now.isBefore(expiresAt));
    }
}
