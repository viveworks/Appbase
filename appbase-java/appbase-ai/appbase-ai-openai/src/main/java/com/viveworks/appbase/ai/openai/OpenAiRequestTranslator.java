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

import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatValidationException;

import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.Objects;

/**
 * Translates a provider-neutral {@link ChatRequest} into the wire-level params the official
 * {@code openai-java} SDK's chat-completions client expects. Request-side only; response/chunk
 * translation back into provider-neutral types is a separate, later piece of this leaf.
 *
 * <p>Every builder method this class calls ({@code model}, {@code addSystemMessage},
 * {@code addUserMessage}, {@code addAssistantMessage}, {@code maxCompletionTokens}) was checked
 * directly against the {@code openai-java:4.42.0} javadoc's method detail before being used here,
 * not assumed from an older or newer release's examples. {@code temperature} was checked against
 * that same javadoc's method summary table only (its detail entry was not individually opened);
 * if a future SDK bump removes or renames it, a leaf compile failure -- not a silent dropped
 * temperature -- is exactly what should happen, so it is called unconditionally once a
 * non-null value is present, with no surrounding try/catch.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class OpenAiRequestTranslator {

    private OpenAiRequestTranslator() {
    }

    /**
     * Builds the wire-level request params for {@code request}.
     *
     * @param request the provider-neutral request to translate
     * @return the translated {@code openai-java} params
     */
    public static ChatCompletionCreateParams toWireParams(final ChatRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder();
        builder.model(request.model());
        for (final ChatMessage message : request.messages()) {
            appendMessage(builder, message);
        }
        if (request.maxOutputTokens() != null) {
            builder.maxCompletionTokens(Long.valueOf(request.maxOutputTokens()));
        }
        if (request.temperature() != null) {
            builder.temperature(request.temperature());
        }
        return builder.build();
    }

    private static void appendMessage(final ChatCompletionCreateParams.Builder builder, final ChatMessage message) {
        switch (message.role()) {
            case SYSTEM -> builder.addSystemMessage(message.content());
            case USER -> builder.addUserMessage(message.content());
            case ASSISTANT -> builder.addAssistantMessage(message.content());
            case TOOL -> throw new ChatValidationException(
                    "role", "TOOL-role messages are not yet supported by the OpenAI leaf");
            default -> throw new IllegalStateException("unreachable: " + message.role());
        }
    }
}
