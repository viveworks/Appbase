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
 * One increment of a streaming {@link ChatModel#stream(ChatRequest)} response.
 *
 * <p>{@code finishReason} and {@code usage} are {@code null} on every non-terminal chunk and both
 * non-null together on the terminal chunk: usage is only known once the provider signals the stream
 * is complete, so a chunk can never report one without the other.
 *
 * @param deltaContent the incremental text this chunk adds; never {@code null}, may be empty on the
 *                     terminal chunk
 * @param finishReason why generation stopped, present only on the terminal chunk
 * @param usage        the actual token/cost usage for the whole stream, present only on the terminal chunk
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record ChatChunk(String deltaContent, FinishReason finishReason, Usage usage) {

    public ChatChunk {
        Objects.requireNonNull(deltaContent, "deltaContent must not be null");
        if ((finishReason == null) != (usage == null)) {
            throw new ChatValidationException(
                    "finishReason/usage", "must both be null or both be present on the same chunk");
        }
    }

    /** {@code true} if this is the terminal chunk of the stream ({@link #finishReason} is present). */
    public boolean isTerminal() {
        return finishReason != null;
    }
}
