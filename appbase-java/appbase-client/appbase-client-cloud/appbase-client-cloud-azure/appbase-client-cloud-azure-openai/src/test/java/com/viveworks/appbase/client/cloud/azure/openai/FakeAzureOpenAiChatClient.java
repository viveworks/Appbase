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

package com.viveworks.appbase.client.cloud.azure.openai;

import com.openai.core.http.AsyncStreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.concurrent.CompletableFuture;

/**
 * Minimal test double for {@link AzureOpenAiChatClient} -- this leaf's own narrow interface, not
 * the SDK's {@code OpenAIClientAsync}, so a hand-written fake implementing it directly is
 * straightforward (see {@link AzureOpenAiChatClient}'s javadoc for why the SDK's own top-level
 * type, with its 29 unrelated abstract accessors, is impractical to fake the same way).
 */
final class FakeAzureOpenAiChatClient implements AzureOpenAiChatClient {

    @FunctionalInterface
    interface CreateChatCompletionCall {
        CompletableFuture<ChatCompletion> apply(ChatCompletionCreateParams params);
    }

    @FunctionalInterface
    interface CreateChatCompletionStreamingCall {
        AsyncStreamResponse<ChatCompletionChunk> apply(ChatCompletionCreateParams params);
    }

    private final CreateChatCompletionCall onCreateChatCompletion;
    private final CreateChatCompletionStreamingCall onCreateChatCompletionStreaming;

    private FakeAzureOpenAiChatClient(final CreateChatCompletionCall onCreateChatCompletion,
                                       final CreateChatCompletionStreamingCall onCreateChatCompletionStreaming)
    {
        this.onCreateChatCompletion = onCreateChatCompletion;
        this.onCreateChatCompletionStreaming = onCreateChatCompletionStreaming;
    }

    static FakeAzureOpenAiChatClient forCreateChatCompletion(final CreateChatCompletionCall onCreateChatCompletion) {
        return new FakeAzureOpenAiChatClient(onCreateChatCompletion, unusedStream());
    }

    static FakeAzureOpenAiChatClient forCreateChatCompletionStreaming(
            final CreateChatCompletionStreamingCall onCreateChatCompletionStreaming)
    {
        return new FakeAzureOpenAiChatClient(unused(), onCreateChatCompletionStreaming);
    }

    /** Wires both operations at once, for a fixture one probe must drive through either call style. */
    static FakeAzureOpenAiChatClient forCreateChatCompletionAndStreaming(
            final CreateChatCompletionCall onCreateChatCompletion,
            final CreateChatCompletionStreamingCall onCreateChatCompletionStreaming)
    {
        return new FakeAzureOpenAiChatClient(onCreateChatCompletion, onCreateChatCompletionStreaming);
    }

    private static CreateChatCompletionCall unused() {
        return params -> {
            throw new UnsupportedOperationException("not wired for this fixture");
        };
    }

    private static CreateChatCompletionStreamingCall unusedStream() {
        return params -> {
            throw new UnsupportedOperationException("not wired for this fixture");
        };
    }

    @Override
    public CompletableFuture<ChatCompletion> createChatCompletion(final ChatCompletionCreateParams params) {
        return onCreateChatCompletion.apply(params);
    }

    @Override
    public AsyncStreamResponse<ChatCompletionChunk> createChatCompletionStreaming(
            final ChatCompletionCreateParams params)
    {
        return onCreateChatCompletionStreaming.apply(params);
    }
}
