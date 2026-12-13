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
 * Immutable provider-neutral chat request.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param requestId stable caller-generated request identity
 * @param model provider-neutral selected model name
 * @param messages ordered conversation messages
 * @param metadata bounded non-secret metadata
 * @since 2.0.0
 */
public record ChatRequest(String requestId, String model, List<ChatMessage> messages,
                          Map<String, String> metadata)
{

    /** Validates and defensively copies this request. */
    public ChatRequest {
        requestId = ChatLimits.requireIdentifier(requestId, "requestId");
        model = ChatLimits.requireIdentifier(model, "model");
        if (messages == null || messages.isEmpty() || messages.size() > ChatLimits.MAX_MESSAGES ||
                messages.stream().anyMatch(message -> message == null))
        {
            throw new ChatValidationException("messages must contain 1 to " +
                    ChatLimits.MAX_MESSAGES + " non-null entries");
        }
        messages = List.copyOf(messages);
        metadata = ChatLimits.copyMetadata(metadata);
    }
}
