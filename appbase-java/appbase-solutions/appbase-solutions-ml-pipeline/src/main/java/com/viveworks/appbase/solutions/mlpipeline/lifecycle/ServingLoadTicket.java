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

import java.util.Objects;

public record ServingLoadTicket(
        String tenant, String modelName, String modelVersion, Sha256Digest artifactDigest,
        Sha256Digest inputSchemaFingerprint, Sha256Digest outputSchemaFingerprint,
        ActivationId activationId, SparkCompatibility compatibility) {
    public ServingLoadTicket {
        tenant = required(tenant, "tenant");
        modelName = required(modelName, "model name");
        modelVersion = required(modelVersion, "model version");
        Objects.requireNonNull(artifactDigest, "artifactDigest");
        Objects.requireNonNull(inputSchemaFingerprint, "inputSchemaFingerprint");
        Objects.requireNonNull(outputSchemaFingerprint, "outputSchemaFingerprint");
        Objects.requireNonNull(activationId, "activationId");
        Objects.requireNonNull(compatibility, "compatibility");
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " is required");
        }
        return value;
    }
}
