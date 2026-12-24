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

package com.viveworks.appbase.client.cloud.gcp.vertexai;

import com.google.genai.ResponseStream;
import com.google.genai.types.Content;
import com.google.genai.types.GenerateContentConfig;
import com.google.genai.types.GenerateContentResponse;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The provider SDK client type this leaf injects as {@code T} into
 * {@link com.viveworks.appbase.ai.cloud.AiCloudClientScope}.
 *
 * <p>Not the literal {@code com.google.genai.Client} SDK entry point directly -- unlike AWS
 * Bedrock's {@code BedrockRuntimeAsyncClient}, which is an interface and so is directly
 * injectable and fakeable, {@code com.google.genai.Client} is a {@code final} concrete class
 * whose {@code models}/{@code async} are plain fields populated by its own constructor, not
 * overridable methods -- a hand-written test double (this leaf's own established style, see
 * {@code appbase-client-cloud-aws-bedrock}'s {@code FakeBedrockRuntimeAsyncClient}) cannot
 * substitute for it the same way. This interface mirrors {@code com.google.genai.AsyncModels}'s
 * own two call signatures exactly, so a real implementation is a trivial one-line delegation to
 * an injected {@code Client}'s {@code async.models} -- the boundary this leaf depends on is
 * still "an injected factory builds the real client," not "this leaf builds its own"; only the
 * shape of {@code T} differs from Bedrock's, for the structural reason above. No production
 * GCP-credential-resolving factory ships this increment, matching the Bedrock leaf's own
 * disclosed scope limit for AWS.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface VertexAiGenerativeClient {

    /**
     * Mirrors {@code com.google.genai.AsyncModels#generateContent(String, List, GenerateContentConfig)}.
     *
     * @param model bound model identifier
     * @param contents ordered conversation turns
     * @param config generation configuration (max tokens, system instruction, ...)
     * @return the provider's asynchronous terminal response
     */
    CompletableFuture<GenerateContentResponse> generateContent(
            String model, List<Content> contents, GenerateContentConfig config);

    /**
     * Mirrors {@code com.google.genai.AsyncModels#generateContentStream(String, List, GenerateContentConfig)}.
     *
     * @param model bound model identifier
     * @param contents ordered conversation turns
     * @param config generation configuration (max tokens, system instruction, ...)
     * @return the provider's asynchronous stream handle -- the caller owns closing it
     */
    CompletableFuture<ResponseStream<GenerateContentResponse>> generateContentStream(
            String model, List<Content> contents, GenerateContentConfig config);
}
