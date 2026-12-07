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

/** Immutable provider limits used for fail-fast validation before provider invocation. */
public record KmsCapabilities(Set<KmsAlgorithm> algorithms, int maxDirectBytes,
                              int maxEnvelopeBytes, boolean aliasRotation) {
    public KmsCapabilities {
        Objects.requireNonNull(algorithms, "algorithms");
        if (algorithms.isEmpty()) {
            throw new IllegalArgumentException("At least one KMS algorithm is required");
        }
        algorithms = Set.copyOf(algorithms);
        if (maxDirectBytes < 1 || maxEnvelopeBytes < 1) {
            throw new IllegalArgumentException("KMS payload limits must be positive");
        }
    }

    /** Rejects unsupported algorithms before a provider transport is invoked. */
    public void requireAlgorithm(final KmsAlgorithm algorithm) {
        Objects.requireNonNull(algorithm, "algorithm");
        if (!algorithms.contains(algorithm)) {
            throw KmsException.invalidRequest("KMS algorithm is not supported by this provider");
        }
    }

    /** Rejects oversized envelope plaintext before a provider transport is invoked. */
    public void requireEnvelopeSize(final int size) {
        if (size < 1 || size > maxEnvelopeBytes) {
            throw KmsException.invalidRequest("Envelope payload is outside provider bounds");
        }
    }

    /** Rejects oversized direct-operation input before provider transport is invoked. */
    public void requireDirectSize(final int size) {
        if (size < 1 || size > maxDirectBytes) {
            throw KmsException.invalidRequest("Direct KMS payload is outside provider bounds");
        }
    }
}
