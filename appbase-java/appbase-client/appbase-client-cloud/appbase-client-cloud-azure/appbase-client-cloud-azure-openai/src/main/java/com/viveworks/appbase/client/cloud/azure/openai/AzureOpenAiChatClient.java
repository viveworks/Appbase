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
 * The provider SDK client type this leaf injects as {@code T} into
 * {@link com.viveworks.appbase.ai.cloud.AiCloudClientScope}.
 *
 * <p>Not the literal {@code com.openai.client.OpenAIClientAsync} SDK entry point -- unlike
 * {@code com.google.genai.Client} (the GCP Vertex AI leaf's reason for its own narrow interface),
 * {@code OpenAIClientAsync} actually is a plain interface and so is technically fakeable. The
 * reason for this narrower interface is different: {@code OpenAIClientAsync} declares 29 unrelated
 * abstract accessors (embeddings, images, audio, files, fine-tuning, batches, moderations,
 * vector stores, and more) that this leaf never calls, so a hand-written test double implementing
 * it directly would need 28 throwaway overrides purely to satisfy the interface, for one that
 * matters. This interface narrows the injected seam to exactly the two chat-completions operations
 * this leaf uses, keeping both the production factory's adapter and the test fixture small and
 * honest about what is actually exercised.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface AzureOpenAiChatClient {

    /**
     * Requests one chat completion. Mirrors {@code OpenAIClientAsync.chat().completions()
     * .create(params, RequestOptions.none())} with the default request options.
     *
     * @param params the chat-completion request, already mapped onto the SDK's wire shape
     * @return a future completed with the provider's response, or completed exceptionally on
     *     a transport/service failure
     */
    CompletableFuture<ChatCompletion> createChatCompletion(ChatCompletionCreateParams params);

    /**
     * Opens one streaming chat completion. Mirrors {@code OpenAIClientAsync.chat().completions()
     * .createStreaming(params, RequestOptions.none())}, which itself returns the stream handle
     * synchronously rather than through a future -- a synchronous failure while opening the
     * stream (for example, request validation) is the caller's responsibility to catch.
     *
     * @param params the chat-completion request, already mapped onto the SDK's wire shape
     * @return the opened stream handle
     */
    AsyncStreamResponse<ChatCompletionChunk> createChatCompletionStreaming(ChatCompletionCreateParams params);
}
