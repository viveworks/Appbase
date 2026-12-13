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
 * Tenant-bound canonical identity used by erasure and registry operations.
 *
 * @author Navaneeth Mysore G
 * @param tenantId authenticated tenant authority
 * @param subjectId opaque canonical subject identity
 * @since 2.0.0
 */
public record CanonicalSubjectRef(String tenantId, String subjectId) {
    public CanonicalSubjectRef {
        tenantId = requireText(tenantId, "tenantId");
        subjectId = requireText(subjectId, "subjectId");
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
