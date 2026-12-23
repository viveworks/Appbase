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

package com.viveworks.appbase.ai;

import java.util.List;

/**
 * One immutable dense embedding vector, positioned to the input it was computed from.
 *
 * @author Navaneeth Mysore G
 * @param inputIndex position of the source input in the originating {@link EmbeddingRequest}
 * @param values the dense vector itself, in provider-reported order
 * @since 2.0.0
 */
public record EmbeddingVector(int inputIndex, List<Float> values) {

    private static final int MAX_DIMENSIONS = 8_192;

    /** Validates and defensively copies this vector. */
    public EmbeddingVector {
        if (inputIndex < 0) {
            throw new EmbeddingValidationException("inputIndex must not be negative");
        }
        if (values == null || values.isEmpty() || values.size() > MAX_DIMENSIONS ||
                values.stream().anyMatch(value -> value == null || !Float.isFinite(value)))
        {
            throw new EmbeddingValidationException("values must contain 1 to " +
                    MAX_DIMENSIONS + " finite entries");
        }
        values = List.copyOf(values);
    }
}
