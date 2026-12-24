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

package com.viveworks.appbase.client.cloud.storage.objectstore;

/**
 * Shared object-key validation for every {@link ObjectStoreAccessor} leaf and {@link Blob}
 * (round-2 review follow-up): an object key is a free-form, path-like identifier -- unlike
 * {@code CloudCredentialReference}'s {@code tenantId}/{@code referenceId}, it legitimately
 * contains {@code '/'} and most other printable characters, so the same narrow charset bound
 * used there does not apply here. What this DOES bound, matching every real provider's own
 * limit (S3/GCS/Azure Blob all cap key/blob names at 1024 bytes): length, and the presence of
 * control characters, which no real object key needs and which a raw, accidentally-passed
 * credential or injection payload is disproportionately likely to contain.
 *
 * <p>This is explicitly NOT a secret-detection control -- a 1024-byte printable string can
 * still coincidentally be a secret. It narrows what is possible without breaking any real
 * object-key shape a caller legitimately needs, the same honest standard
 * {@code CloudCredentialReference}'s own bound documents itself against.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ObjectKeys {

    private static final int MAX_LENGTH = 1024;

    private ObjectKeys() {
    }

    /**
     * Validates {@code key} against the bound this class documents.
     *
     * @param key the candidate object key
     * @return {@code key}, unchanged, if it passes
     * @throws IllegalArgumentException if {@code key} is blank, over {@link #MAX_LENGTH} bytes, or contains a
     *         control character
     */
    public static String requireValid(final String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (key.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "key must not exceed " + MAX_LENGTH + " characters (matches every real provider's own limit)");
        }
        for (int i = 0; i < key.length(); i++) {
            if (Character.isISOControl(key.charAt(i))) {
                throw new IllegalArgumentException("key must not contain a control character");
            }
        }
        return key;
    }
}
