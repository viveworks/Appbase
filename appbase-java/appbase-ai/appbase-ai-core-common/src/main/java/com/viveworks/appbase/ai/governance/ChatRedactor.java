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

package com.viveworks.appbase.ai.governance;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;

/**
 * Fail-closed policy boundary for chat data entering or leaving a provider leaf.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface ChatRedactor {

    /**
     * Redacts a caller request before it reaches a provider.
     *
     * @param request caller request
     * @return provider-safe request
     */
    ChatRequest redactRequest(ChatRequest request);

    /**
     * Redacts a provider response before it reaches the caller.
     *
     * @param response provider response
     * @return caller-safe response
     */
    ChatResponse redactResponse(ChatResponse response);

    /**
     * Redacts one provider stream chunk before it reaches the caller.
     *
     * @param chunk provider stream chunk
     * @return caller-safe chunk
     */
    ChatChunk redactChunk(ChatChunk chunk);

    /**
     * Produces a failure which retains no unsafe message, cause, suppressed failure, or stack data
     * from the provider boundary.
     *
     * @param failure unsafe provider failure
     * @return caller-safe failure
     */
    RuntimeException redactFailure(Throwable failure);

    /**
     * Creates isolated state for one streaming subscription. Implementations which cannot safely
     * redact across chunk boundaries fail closed by default.
     *
     * @return per-subscription stream redactor
     * @throws ChatRedactionException when cross-chunk redaction is not supported
     */
    default ChatStreamRedactor newStreamRedactor() {
        throw new ChatRedactionException();
    }
}
