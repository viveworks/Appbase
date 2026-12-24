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
import java.util.Map;

/**
 * Immutable provider-neutral embedding request. Mirrors {@link ChatRequest}'s shape.
 *
 * @author Navaneeth Mysore G
 * @param requestId stable caller-generated request identity
 * @param model provider-neutral selected model name
 * @param inputs ordered texts to embed, one {@link EmbeddingVector} per entry in the response
 * @param metadata bounded non-secret metadata
 * @since 2.0.0
 */
public record EmbeddingRequest(String requestId, String model, List<String> inputs,
                               Map<String, String> metadata)
{

    /** Largest number of inputs one request may batch. */
    public static final int MAX_INPUTS = 96;

    /** Validates and defensively copies this request. */
    public EmbeddingRequest {
        requestId = ChatLimits.requireIdentifier(requestId, "requestId");
        model = ChatLimits.requireIdentifier(model, "model");
        if (inputs == null || inputs.isEmpty() || inputs.size() > MAX_INPUTS ||
                inputs.stream().anyMatch(input -> input == null || input.isEmpty()))
        {
            throw new EmbeddingValidationException("inputs must contain 1 to " + MAX_INPUTS +
                    " non-empty entries");
        }
        inputs = List.copyOf(inputs);
        metadata = ChatLimits.copyMetadata(metadata);
    }
}
