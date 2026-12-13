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

package com.viveworks.appbase.dataeng.subjectregistry;

import java.util.Objects;

/**
 * Sensitive identifier accepted only by the tenant-authorized resolution seam.
 *
 * @author Navaneeth Mysore G
 * @param type identifier type
 * @param issuer identifier authority
 * @param value sensitive raw value
 * @since 2.0.0
 */
public record RawSubjectIdentifier(String type, String issuer, String value) {
    public RawSubjectIdentifier {
        type = requireText(type, "type");
        issuer = requireText(issuer, "issuer");
        value = requireText(value, "value");
    }

    @Override
    public String toString() {
        return "RawSubjectIdentifier{type='" + type + "', issuer='" + issuer +
                "', value='[REDACTED]'}";
    }

    private static String requireText(final String candidate, final String name) {
        Objects.requireNonNull(candidate, name);
        if (candidate.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return candidate;
    }
}
