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

import java.util.Objects;

/**
 * Caller idempotency identity plus a digest of tenant, subject, scope, basis, and payload.
 *
 * @author Navaneeth Mysore G
 * @param idempotencyKey caller-stable request identity
 * @param requestDigest canonical request digest
 * @since 2.0.0
 */
public record ErasureRequestFingerprint(String idempotencyKey, String requestDigest) {
    public ErasureRequestFingerprint {
        idempotencyKey = requireText(idempotencyKey, "idempotencyKey");
        requestDigest = requireText(requestDigest, "requestDigest");
    }

    /**
     * Rejects reuse of the idempotency key for different request content.
     *
     * @param other incoming request fingerprint
     * @throws ErasureRequestConflictException when the key matches but content differs
     */
    public void assertCompatible(final ErasureRequestFingerprint other) {
        Objects.requireNonNull(other, "other");
        if (idempotencyKey.equals(other.idempotencyKey) && !equals(other)) {
            throw new ErasureRequestConflictException();
        }
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
