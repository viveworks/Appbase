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

import java.util.List;

/**
 * Per-subscription stateful stream policy. Implementations may delay and reshape chunks so a
 * sensitive token split at an arbitrary provider boundary is never released in fragments.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface ChatStreamRedactor {

    /**
     * Redacts the next provider chunk while retaining any possibly sensitive suffix.
     *
     * @param chunk next provider chunk
     * @return zero or more caller-safe ordered chunks
     */
    List<ChatChunk> redact(ChatChunk chunk);

    /**
     * Completes redaction after the provider publisher terminates.
     *
     * @return caller-safe chunks retained when the provider publisher completes
     */
    List<ChatChunk> complete();

    /**
     * Clears retained state when downstream cancels.
     */
    void cancel();
}
