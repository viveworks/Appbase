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
 * Minimal test double for {@link VertexAiGenerativeClient} -- this leaf's own narrow interface,
 * not the SDK's {@code Client}, so a hand-written fake implementing it directly is
 * straightforward (see {@link VertexAiGenerativeClient}'s javadoc for why the SDK's own
 * top-level type cannot be faked the same way).
 */
final class FakeVertexAiGenerativeClient implements VertexAiGenerativeClient {

    @FunctionalInterface
    interface GenerateContentCall {
        CompletableFuture<GenerateContentResponse> apply(String model, List<Content> contents, GenerateContentConfig config);
    }

    @FunctionalInterface
    interface GenerateContentStreamCall {
        CompletableFuture<ResponseStream<GenerateContentResponse>> apply(
                String model, List<Content> contents, GenerateContentConfig config);
    }

    private final GenerateContentCall onGenerateContent;
    private final GenerateContentStreamCall onGenerateContentStream;

    private FakeVertexAiGenerativeClient(final GenerateContentCall onGenerateContent,
                                          final GenerateContentStreamCall onGenerateContentStream)
    {
        this.onGenerateContent = onGenerateContent;
        this.onGenerateContentStream = onGenerateContentStream;
    }

    static FakeVertexAiGenerativeClient forGenerateContent(final GenerateContentCall onGenerateContent) {
        return new FakeVertexAiGenerativeClient(onGenerateContent, unusedStream());
    }

    static FakeVertexAiGenerativeClient forGenerateContentStream(final GenerateContentStreamCall onGenerateContentStream) {
        return new FakeVertexAiGenerativeClient(unused(), onGenerateContentStream);
    }

    /** Wires both operations at once, for a fixture one probe must drive through either call style. */
    static FakeVertexAiGenerativeClient forGenerateContentAndStream(
            final GenerateContentCall onGenerateContent, final GenerateContentStreamCall onGenerateContentStream)
    {
        return new FakeVertexAiGenerativeClient(onGenerateContent, onGenerateContentStream);
    }

    private static GenerateContentCall unused() {
        return (model, contents, config) -> {
            throw new UnsupportedOperationException("not wired for this fixture");
        };
    }

    private static GenerateContentStreamCall unusedStream() {
        return (model, contents, config) -> {
            throw new UnsupportedOperationException("not wired for this fixture");
        };
    }

    @Override
    public CompletableFuture<GenerateContentResponse> generateContent(
            final String model, final List<Content> contents, final GenerateContentConfig config)
    {
        return onGenerateContent.apply(model, contents, config);
    }

    @Override
    public CompletableFuture<ResponseStream<GenerateContentResponse>> generateContentStream(
            final String model, final List<Content> contents, final GenerateContentConfig config)
    {
        return onGenerateContentStream.apply(model, contents, config);
    }
}
