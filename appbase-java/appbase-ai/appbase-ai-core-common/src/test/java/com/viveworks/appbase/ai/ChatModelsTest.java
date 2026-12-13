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

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatModelsTest {

    @Test
    void modelsDefensivelyCopyCollections() {
        final Map<String, String> metadata = new HashMap<>();
        metadata.put("trace", "safe");
        final ChatMessage message = new ChatMessage(ChatRole.USER, "hello", metadata);
        final List<ChatMessage> messages = new ArrayList<>();
        messages.add(message);
        final ChatRequest request = new ChatRequest("request-1", "model-1", messages, metadata);

        metadata.put("later", "mutation");
        messages.clear();

        assertEquals(Map.of("trace", "safe"), message.metadata());
        assertEquals(1, request.messages().size());
        assertEquals(Map.of("trace", "safe"), request.metadata());
        assertThrows(UnsupportedOperationException.class,
                () -> request.metadata().put("forbidden", "change"));
    }

    @Test
    void rejectsInvalidRoleContentAndRequestBounds() {
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(null, "hello", Map.of()));
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(ChatRole.USER, " ", Map.of()));
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(ChatRole.USER,
                        "x".repeat(ChatLimits.MAX_CONTENT_LENGTH + 1), Map.of()));
        assertThrows(ChatValidationException.class,
                () -> new ChatRequest("request-1", "model-1", List.of(), Map.of()));
    }

    @Test
    void rejectsInvalidMetadataBounds() {
        final Map<String, String> tooMany = new HashMap<>();
        for (int index = 0; index <= ChatLimits.MAX_METADATA_ENTRIES; index++) {
            tooMany.put("key-" + index, "value");
        }
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(ChatRole.USER, "hello", tooMany));
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(ChatRole.USER, "hello", Map.of(" ", "value")));
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(ChatRole.USER, "hello",
                        Map.of("key", "x".repeat(ChatLimits.MAX_METADATA_VALUE_LENGTH + 1))));
    }

    @Test
    void responseRequiresAssistantMessageAndUsage() {
        final ChatMessage user = new ChatMessage(ChatRole.USER, "hello", Map.of());
        assertThrows(ChatValidationException.class,
                () -> new ChatResponse("request-1", user, FinishReason.STOP,
                        new TokenUsage(1, 1), Map.of()));
        final ChatMessage assistant = new ChatMessage(ChatRole.ASSISTANT, "hi", Map.of());
        final ChatResponse response = new ChatResponse("request-1", assistant,
                FinishReason.STOP, new TokenUsage(2, 3), Map.of());
        assertEquals(5, response.usage().totalTokens());
    }

    @Test
    void chunkAndUsageEnforceTerminalAndNumericBounds() {
        assertThrows(ChatValidationException.class, () -> new TokenUsage(-1, 0));
        assertThrows(ChatValidationException.class,
                () -> new TokenUsage(Long.MAX_VALUE, 1));
        assertThrows(ChatValidationException.class,
                () -> new ChatChunk("request-1", -1, "content", Optional.empty(),
                        Optional.empty(), Map.of()));
        assertThrows(ChatValidationException.class,
                () -> new ChatChunk("request-1", 0, "content", null,
                        Optional.empty(), Map.of()));
        assertThrows(ChatValidationException.class,
                () -> new ChatChunk("request-1", 0, "content", Optional.empty(),
                        Optional.of(new TokenUsage(1, 1)), Map.of()));

        final ChatChunk terminal = new ChatChunk("request-1", 1, "",
                Optional.of(FinishReason.STOP), Optional.of(new TokenUsage(1, 2)), Map.of());
        assertTrue(terminal.finishReason().isPresent());
    }

    @Test
    void capabilitiesAreImmutableAndNonEmpty() {
        final Set<ChatCapability> values = new HashSet<>();
        values.add(ChatCapability.COMPLETION);
        final ChatModelCapabilities capabilities =
                new ChatModelCapabilities("provider", "model", values);
        values.clear();

        assertTrue(capabilities.supports(ChatCapability.COMPLETION));
        assertThrows(UnsupportedOperationException.class,
                () -> capabilities.capabilities().add(ChatCapability.STREAMING));
        assertThrows(ChatValidationException.class,
                () -> new ChatModelCapabilities("provider", "model", Set.of()));
    }
}
