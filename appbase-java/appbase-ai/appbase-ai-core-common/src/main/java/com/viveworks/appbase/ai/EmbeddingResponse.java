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
 * Immutable terminal response from an embedding model. Mirrors {@link ChatResponse}'s shape.
 *
 * @author Navaneeth Mysore G
 * @param requestId originating request identity
 * @param embeddings one vector per originating {@link EmbeddingRequest#inputs()} entry, in order
 * @param usage provider-reported token usage; {@link TokenUsage#outputTokens()} is always
 *              {@code 0} here -- an embedding call has no generative half
 * @param metadata bounded non-secret metadata
 * @since 2.0.0
 */
public record EmbeddingResponse(String requestId, List<EmbeddingVector> embeddings,
                                TokenUsage usage, Map<String, String> metadata)
{

    /** Validates and defensively copies this response. */
    public EmbeddingResponse {
        requestId = ChatLimits.requireIdentifier(requestId, "requestId");
        if (embeddings == null || embeddings.isEmpty() ||
                embeddings.size() > EmbeddingRequest.MAX_INPUTS ||
                embeddings.stream().anyMatch(vector -> vector == null))
        {
            throw new EmbeddingValidationException("embeddings must contain 1 to " +
                    EmbeddingRequest.MAX_INPUTS + " non-null entries");
        }
        embeddings = List.copyOf(embeddings);
        if (usage == null) {
            throw new EmbeddingValidationException("usage must not be null");
        }
        metadata = ChatLimits.copyMetadata(metadata);
    }
}
