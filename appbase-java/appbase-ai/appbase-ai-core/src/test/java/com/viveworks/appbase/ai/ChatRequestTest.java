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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class ChatRequestTest {

    private static List<ChatMessage> oneMessage() {
        return List.of(new ChatMessage(ChatRole.USER, "hello"));
    }

    @Test
    void aWellFormedRequestConstructsSuccessfully() {
        final ChatRequest request = new ChatRequest("gpt-4o", oneMessage(), 100, 0.7, Map.of("tenant", "acme"));
        assertEquals("gpt-4o", request.model());
        assertEquals(1, request.messages().size());
    }

    @Test
    void aBlankModelIsRejected() {
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class, () -> new ChatRequest("  ", oneMessage(), null, null, Map.of()));
        assertEquals("model", thrown.field());
    }

    @Test
    void anEmptyMessageListIsRejected() {
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class, () -> new ChatRequest("gpt-4o", List.of(), null, null, Map.of()));
        assertEquals("messages", thrown.field());
    }

    @Test
    void aMessageListOverTheBoundIsRejected() {
        final List<ChatMessage> tooMany =
                Stream.generate(() -> new ChatMessage(ChatRole.USER, "hi"))
                        .limit(ChatRequest.MAX_MESSAGES + 1)
                        .toList();
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class, () -> new ChatRequest("gpt-4o", tooMany, null, null, Map.of()));
        assertEquals("messages", thrown.field());
    }

    @Test
    void aZeroMaxOutputTokensIsRejected() {
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class,
                () -> new ChatRequest("gpt-4o", oneMessage(), 0, null, Map.of()));
        assertEquals("maxOutputTokens", thrown.field());
    }

    @Test
    void aMaxOutputTokensOverTheCeilingIsRejected() {
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class,
                () -> new ChatRequest(
                        "gpt-4o", oneMessage(), ChatRequest.MAX_OUTPUT_TOKENS_CEILING + 1, null, Map.of()));
        assertEquals("maxOutputTokens", thrown.field());
    }

    @Test
    void aNegativeTemperatureIsRejected() {
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class,
                () -> new ChatRequest("gpt-4o", oneMessage(), null, -0.1, Map.of()));
        assertEquals("temperature", thrown.field());
    }

    @Test
    void aTemperatureAboveTwoIsRejected() {
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class,
                () -> new ChatRequest("gpt-4o", oneMessage(), null, 2.1, Map.of()));
        assertEquals("temperature", thrown.field());
    }

    @Test
    void metadataOverTheEntryCountBoundIsRejected() {
        final Map<String, String> tooMany = new HashMap<>();
        for (int i = 0; i < ChatRequest.MAX_METADATA_ENTRIES + 1; i++) {
            tooMany.put("key" + i, "value");
        }
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class,
                () -> new ChatRequest("gpt-4o", oneMessage(), null, null, tooMany));
        assertEquals("metadata", thrown.field());
    }

    @Test
    void aMetadataValueOverTheLengthBoundIsRejected() {
        final Map<String, String> metadata = Map.of("key", "x".repeat(ChatRequest.MAX_METADATA_VALUE_LENGTH + 1));
        final ChatValidationException thrown = assertThrows(
                ChatValidationException.class,
                () -> new ChatRequest("gpt-4o", oneMessage(), null, null, metadata));
        assertEquals("metadata", thrown.field());
    }

    @Test
    void theMessageListIsDefensivelyCopiedAndImmutable() {
        final List<ChatMessage> mutable = new ArrayList<>(oneMessage());
        final ChatRequest request = new ChatRequest("gpt-4o", mutable, null, null, Map.of());
        mutable.add(new ChatMessage(ChatRole.USER, "second"));
        assertEquals(1, request.messages().size());
        assertThrows(UnsupportedOperationException.class, () -> request.messages().add(
                new ChatMessage(ChatRole.USER, "third")));
    }

    @Test
    void theMetadataMapIsDefensivelyCopiedAndImmutable() {
        final Map<String, String> mutable = new HashMap<>(Map.of("a", "b"));
        final ChatRequest request = new ChatRequest("gpt-4o", oneMessage(), null, null, mutable);
        mutable.put("c", "d");
        assertEquals(1, request.metadata().size());
        assertThrows(UnsupportedOperationException.class, () -> request.metadata().put("e", "f"));
    }
}
