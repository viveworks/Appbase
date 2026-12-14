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

import com.openai.client.OpenAIClientAsync;
import com.openai.core.http.AsyncStreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Official-SDK implementation of the injected OpenAI transport seam.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class OpenAiSdkAsyncTransport implements OpenAiAsyncTransport {

    private final OpenAIClientAsync client;

    /**
     * Creates a transport around an externally configured client.
     * Credentials remain owned by the client and are never retained by this leaf.
     *
     * @param client configured official async client
     */
    public OpenAiSdkAsyncTransport(final OpenAIClientAsync client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    @Override
    public CompletableFuture<ChatCompletion> complete(final ChatCompletionCreateParams params) {
        return client.chat().completions().create(params);
    }

    @Override
    public AsyncStreamResponse<ChatCompletionChunk> stream(
            final ChatCompletionCreateParams params)
    {
        return client.chat().completions().createStreaming(params);
    }
}
