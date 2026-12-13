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

import java.util.Objects;

/**
 * One immutable, provider-neutral message in a {@link ChatRequest}'s conversation.
 *
 * <p>{@code content} is bounded to {@link #MAX_CONTENT_LENGTH} characters: a structural,
 * always-on invariant this record enforces at construction (see {@link ChatRequest}'s own
 * class documentation for how this differs from the governed decorator's later, policy-level
 * redaction step). A message cannot exist in an invalid state once constructed.
 *
 * @param role    who/what produced this message
 * @param content the message text; never {@code null}, never blank, never longer than
 *                {@link #MAX_CONTENT_LENGTH} characters
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record ChatMessage(ChatRole role, String content) {

    /** The maximum length, in characters, a single message's {@link #content} may have. */
    public static final int MAX_CONTENT_LENGTH = 100_000;

    public ChatMessage {
        Objects.requireNonNull(role, "role must not be null");
        Objects.requireNonNull(content, "content must not be null");
        if (content.isBlank()) {
            throw new ChatValidationException("content", "must not be blank");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new ChatValidationException(
                    "content",
                    "must not exceed " + MAX_CONTENT_LENGTH + " characters, was " + content.length());
        }
    }
}
