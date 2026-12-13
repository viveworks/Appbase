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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.ChatValidationException;

import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Deliberately black-box: this leaf's dependency is the real {@code openai-java} SDK, and only its
 * {@code ChatCompletionCreateParams.Builder} methods are independently verified against its javadoc
 * (see {@link OpenAiRequestTranslator}'s own class-level note) -- not its built params' own
 * accessors. These tests check that translation succeeds/fails as expected, not the wire shape of
 * what it produces.
 */
class OpenAiRequestTranslatorTest {

    @Test
    void translatesASystemUserAssistantConversationWithoutThrowing() {
        final ChatRequest request = new ChatRequest(
                "gpt-test",
                List.of(
                        new ChatMessage(ChatRole.SYSTEM, "be concise"),
                        new ChatMessage(ChatRole.USER, "hi"),
                        new ChatMessage(ChatRole.ASSISTANT, "hello")),
                256,
                0.2,
                Map.of());

        final ChatCompletionCreateParams wireParams = OpenAiRequestTranslator.toWireParams(request);
        assertNotNull(wireParams);
    }

    @Test
    void translatesARequestWithNoMaxTokensOrTemperatureWithoutThrowing() {
        final ChatRequest request = new ChatRequest(
                "gpt-test", List.of(new ChatMessage(ChatRole.USER, "hi")), null, null, Map.of());

        final ChatCompletionCreateParams wireParams = OpenAiRequestTranslator.toWireParams(request);
        assertNotNull(wireParams);
    }

    @Test
    void aToolRoleMessageIsRejectedAsUnsupportedRatherThanSilentlyMistranslated() {
        final ChatRequest request = new ChatRequest(
                "gpt-test", List.of(new ChatMessage(ChatRole.TOOL, "tool output")), null, null, Map.of());

        assertThrows(ChatValidationException.class, () -> OpenAiRequestTranslator.toWireParams(request));
    }
}
