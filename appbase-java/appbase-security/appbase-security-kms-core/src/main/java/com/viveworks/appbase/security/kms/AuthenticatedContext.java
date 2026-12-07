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

package com.viveworks.appbase.security.kms;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Immutable, bounded authenticated context bound to cryptographic operations. */
public record AuthenticatedContext(Map<String, String> values) {
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_COMPONENT_LENGTH = 256;

    public AuthenticatedContext {
        Objects.requireNonNull(values, "values");
        if (values.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Authenticated context has too many entries");
        }
        final TreeMap<String, String> copy = new TreeMap<>();
        values.forEach((key, value) -> {
            if (key == null || key.isBlank() || key.length() > MAX_COMPONENT_LENGTH
                    || value == null || value.length() > MAX_COMPONENT_LENGTH) {
                throw new IllegalArgumentException("Authenticated context contains an invalid entry");
            }
            copy.put(key, value);
        });
        values = Map.copyOf(copy);
    }

    /** Creates an immutable authenticated context. */
    public static AuthenticatedContext of(final Map<String, String> values) {
        return new AuthenticatedContext(values);
    }

    /** Returns an empty context. */
    public static AuthenticatedContext empty() {
        return new AuthenticatedContext(Map.of());
    }
}
