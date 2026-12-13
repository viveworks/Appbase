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
import java.util.Set;

/**
 * Canonically ordered logical scope included in request fingerprinting.
 *
 * @author Navaneeth Mysore G
 * @param domains non-empty logical data domains
 * @since 2.0.0
 */
public record ErasureScope(Set<String> domains) {
    public ErasureScope {
        Objects.requireNonNull(domains, "domains");
        if (domains.isEmpty() || domains.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("domains must contain only non-blank values");
        }
        domains = Set.copyOf(domains);
    }
}
