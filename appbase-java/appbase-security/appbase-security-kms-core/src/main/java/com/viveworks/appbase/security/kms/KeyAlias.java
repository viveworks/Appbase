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

import java.util.Objects;
import java.util.regex.Pattern;

/** A provider-neutral, application-owned key alias. */
public record KeyAlias(String value) {
    private static final Pattern PORTABLE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    public KeyAlias {
        Objects.requireNonNull(value, "value");
        if (!PORTABLE.matcher(value).matches()) {
            throw new IllegalArgumentException("Key alias must be a portable identifier");
        }
    }

    /** Creates a validated key alias. */
    public static KeyAlias of(final String value) {
        return new KeyAlias(value);
    }
}
