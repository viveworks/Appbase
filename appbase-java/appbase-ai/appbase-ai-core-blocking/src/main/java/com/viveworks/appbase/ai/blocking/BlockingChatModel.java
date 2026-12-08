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

package com.viveworks.appbase.ai.blocking;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;

import java.util.stream.Stream;

/**
 * Provider-neutral, synchronous chat model contract. An independent, first-class sibling of
 * {@code com.viveworks.appbase.ai.ChatModel} — not a facade or wrapper over it — consuming the
 * identical neutral request/response/message/chunk/usage/error models so both styles accept and
 * reject the same request shapes.
 *
 * <p>The streaming method returns a lazily-populated, {@link AutoCloseable}
 * {@link Stream}: a caller MUST consume it inside a try-with-resources block (or otherwise call
 * {@link Stream#close()}) so that closing early — before the stream is exhausted — releases the
 * underlying transport, the synchronous equivalent of cancelling a reactive subscription. This
 * module deliberately returns {@code Stream<ChatChunk>} rather than {@code Iterator<ChatChunk>}:
 * no existing blocking-streaming leaf precedent was found elsewhere in this codebase at the time
 * this module was added, and {@code Stream} was chosen over a bare {@code Iterator} because it is
 * {@link AutoCloseable} and composes with the standard library's terminal operations without an
 * extra adapter.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public interface BlockingChatModel {

    /**
     * Describes the bound provider/model surface.
     *
     * @return immutable capabilities
     */
    ChatModelCapabilities capabilities();

    /**
     * Produces one terminal response, blocking the calling thread until it is available or a
     * provider failure is thrown.
     *
     * @param request validated provider-neutral request
     * @return terminal response
     */
    ChatResponse complete(ChatRequest request);

    /**
     * Produces ordered chunks on the calling thread. The returned stream is {@link AutoCloseable};
     * closing it before exhaustion releases the underlying transport.
     *
     * @param request validated provider-neutral request
     * @return ordered, closeable chunk stream
     */
    Stream<ChatChunk> stream(ChatRequest request);
}
