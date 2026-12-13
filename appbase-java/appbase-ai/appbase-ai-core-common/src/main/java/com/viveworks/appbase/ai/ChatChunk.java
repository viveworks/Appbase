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

import java.util.Map;
import java.util.Optional;

/**
 * Immutable ordered chunk from a streaming chat response.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param requestId originating request identity
 * @param sequence zero-based monotonically increasing sequence
 * @param content incremental content, possibly empty on the terminal chunk
 * @param finishReason terminal reason when this is the final chunk
 * @param usage terminal provider usage when available
 * @param metadata bounded non-secret metadata
 * @since 2.0.0
 */
public record ChatChunk(String requestId, long sequence, String content,
                        Optional<FinishReason> finishReason, Optional<TokenUsage> usage,
                        Map<String, String> metadata)
{

    /** Validates and defensively copies this chunk. */
    public ChatChunk {
        requestId = ChatLimits.requireIdentifier(requestId, "requestId");
        if (sequence < 0) {
            throw new ChatValidationException("sequence must not be negative");
        }
        if (finishReason == null || usage == null) {
            throw new ChatValidationException("finishReason and usage optionals must not be null");
        }
        if (usage.isPresent() && finishReason.isEmpty()) {
            throw new ChatValidationException("usage is valid only on a terminal chunk");
        }
        content = ChatLimits.requireContent(content, "content", finishReason.isPresent());
        metadata = ChatLimits.copyMetadata(metadata);
    }
}
