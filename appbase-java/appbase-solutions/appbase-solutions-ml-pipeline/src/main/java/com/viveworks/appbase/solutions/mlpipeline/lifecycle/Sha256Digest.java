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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import java.util.Locale;
import java.util.regex.Pattern;

public record Sha256Digest(String hex) {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    public Sha256Digest {
        if (hex == null || !SHA256.matcher(hex).matches()) {
            throw new IllegalArgumentException("expected a lowercase SHA-256 digest");
        }
    }

    public static Sha256Digest parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("digest is required");
        }
        return new Sha256Digest(value.toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return hex;
    }
}
