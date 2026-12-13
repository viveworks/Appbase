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

package com.viveworks.appbase.ai.blocking.consumer;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.blocking.BlockingChatModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Compiled and resolved as a fully separate Maven consumer project declaring only
 * {@code appbase-ai-core-blocking} as a dependency (see {@code consumer-pom.xml}). Unlike
 * {@code DualApiSharedContractConsumerTest}, which legitimately depends on both API styles and
 * Reactor to prove they share one contract, this project's own resolved dependency graph is the
 * proof that a real blocking-only downstream consumer never receives Reactor, or the reactive
 * {@code ChatModel}, transitively through {@code appbase-ai-core-blocking}.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 */
class BlockingOnlyConsumerTest {

    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void thisConsumersOwnResolvedClasspathNeverContainsReactor() {
        final ClassLoader classpath = BlockingOnlyConsumerTest.class.getClassLoader();
        for (String typeName : List.of(
                "reactor.core.publisher.Mono",
                "reactor.core.publisher.Flux",
                "com.viveworks.appbase.ai.ChatModel")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(typeName, false, classpath),
                    typeName + " must not be resolvable from a blocking-only consumer's own "
                            + "independently-resolved dependency graph");
        }
    }

    @Test
    void blockingContractIsUsableWithOnlyTheDeclaredDependency() {
        final ChatResponse response = new ChatResponse("request-1",
                new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()), FinishReason.STOP,
                new TokenUsage(1, 1), Map.of());
        final List<ChatChunk> chunks = List.of(
                new ChatChunk("request-1", 0, "done", Optional.empty(), Optional.empty(), Map.of()));
        final BlockingChatModel model = new BlockingChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("provider", "model-1",
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }

            @Override
            public ChatResponse complete(final ChatRequest request) {
                return response;
            }

            @Override
            public Stream<ChatChunk> stream(final ChatRequest request) {
                return chunks.stream();
            }
        };

        assertEquals(response, model.complete(REQUEST));
        try (Stream<ChatChunk> stream = model.stream(REQUEST)) {
            assertEquals(chunks, stream.toList());
        }
    }
}
