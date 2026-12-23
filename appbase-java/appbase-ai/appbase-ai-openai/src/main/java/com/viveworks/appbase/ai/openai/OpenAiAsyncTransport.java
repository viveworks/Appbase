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

package com.viveworks.appbase.ai.openai;

import com.openai.core.http.AsyncStreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.concurrent.CompletableFuture;

/**
 * Injectable asynchronous OpenAI transport seam.
 *
 * <p>The official SDK wire types remain confined to this provider leaf. Implementations must
 * return a fresh single-subscriber stream for every invocation.</p>
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface OpenAiAsyncTransport {

    /**
     * Starts one non-streaming chat completion.
     *
     * <p>With the pinned official SDK, cancelling the returned future is the supported
     * cancellation boundary and does not guarantee that the upstream HTTP exchange is
     * aborted.</p>
     *
     * @param params official SDK request
     * @return cancellable SDK completion future
     */
    CompletableFuture<ChatCompletion> complete(ChatCompletionCreateParams params);

    /**
     * Starts one streaming chat completion.
     *
     * @param params official SDK request
     * @return closeable SDK stream
     */
    AsyncStreamResponse<ChatCompletionChunk> stream(ChatCompletionCreateParams params);
}
