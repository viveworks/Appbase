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
import java.util.Set;

/** An application-directed request to advance an alias to a new key version. */
public record RotationRequest(KeyAlias alias, Set<KeyPurpose> purposes, KmsAlgorithm algorithm) {
    public RotationRequest {
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(purposes, "purposes");
        if (purposes.isEmpty()) {
            throw new IllegalArgumentException("At least one key purpose is required");
        }
        purposes = Set.copyOf(purposes);
        Objects.requireNonNull(algorithm, "algorithm");
    }
}
