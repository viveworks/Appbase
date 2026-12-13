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

/**
 * Immutable terminal response from a chat model.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param requestId originating request identity
 * @param message assistant response
 * @param finishReason terminal reason
 * @param usage provider-reported token usage
 * @param metadata bounded non-secret metadata
 * @since 2.0.0
 */
public record ChatResponse(String requestId, ChatMessage message, FinishReason finishReason,
                           TokenUsage usage, Map<String, String> metadata)
{

    /** Validates and defensively copies this response. */
    public ChatResponse {
        requestId = ChatLimits.requireIdentifier(requestId, "requestId");
        if (message == null || message.role() != ChatRole.ASSISTANT) {
            throw new ChatValidationException("response message must use the ASSISTANT role");
        }
        if (finishReason == null) {
            throw new ChatValidationException("finishReason must not be null");
        }
        if (usage == null) {
            throw new ChatValidationException("usage must not be null");
        }
        metadata = ChatLimits.copyMetadata(metadata);
    }
}
