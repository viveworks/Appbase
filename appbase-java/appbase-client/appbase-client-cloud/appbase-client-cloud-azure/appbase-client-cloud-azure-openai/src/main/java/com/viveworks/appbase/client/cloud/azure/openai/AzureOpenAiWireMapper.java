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

import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessageParam;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;

import java.util.List;
import java.util.Optional;

/**
 * Maps the provider-neutral chat contract onto the OpenAI Java SDK's wire shape. Unlike Gemini
 * (one combined {@code systemInstruction} field) or Bedrock (a dedicated system-message list),
 * this SDK's chat-completions request has no singular system slot: every {@link ChatMessage} maps
 * onto the ordered {@code messages} list in place, preserving the caller's own ordering --
 * {@link ChatRole#SYSTEM} via {@code addSystemMessage}, {@link ChatRole#USER} via
 * {@code addUserMessage}, {@link ChatRole#ASSISTANT} via the generic {@code addMessage} (this SDK
 * has no {@code addAssistantMessage} convenience).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class AzureOpenAiWireMapper {

    private AzureOpenAiWireMapper() {
    }

    static ChatCompletionCreateParams toParams(final ChatRequest request, final String model,
                                                final long maxCompletionTokens)
    {
        final ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder()
                .model(model)
                .maxCompletionTokens(maxCompletionTokens);
        for (final ChatMessage message : request.messages()) {
            switch (message.role()) {
                case SYSTEM -> builder.addSystemMessage(message.content());
                case USER -> builder.addUserMessage(message.content());
                case ASSISTANT -> builder.addMessage(ChatCompletionMessageParam.ofAssistant(
                        ChatCompletionAssistantMessageParam.builder().content(message.content()).build()));
                default -> throw new IllegalArgumentException("unsupported role: " + message.role());
            }
        }
        return builder.build();
    }

    /** Returns the first choice's finish reason, present only on a terminal response. */
    static Optional<FinishReason> toFinishReason(final ChatCompletion response) {
        return firstChoice(response).flatMap(ChatCompletion.Choice::finishReason)
                .map(reason -> mapFinishReason(reason.asString()));
    }

    /** Returns the first choice's finish reason for one streamed chunk, when this is the terminal chunk. */
    static Optional<FinishReason> toFinishReason(final ChatCompletionChunk.Choice choice) {
        return choice.finishReason().map(reason -> mapFinishReason(reason.asString()));
    }

    /** Returns the first choice's assistant message content, or {@code null} if absent. */
    static String toContent(final ChatCompletion response) {
        return firstChoice(response).flatMap(ChatCompletion.Choice::message)
                .flatMap(message -> message.content()).orElse(null);
    }

    /** Returns one streamed chunk's incremental delta text, or {@code null} if absent. */
    static String toDeltaText(final ChatCompletionChunk.Choice choice) {
        return choice.delta().flatMap(delta -> delta.content()).orElse(null);
    }

    /** Returns usage once both counters are reported, {@code null} otherwise (never guessed). */
    static TokenUsage toUsage(final ChatCompletion response) {
        return response.usage()
                .flatMap(usage -> usage.promptTokens().flatMap(prompt ->
                        usage.completionTokens().map(completion -> new TokenUsage(prompt, completion))))
                .orElse(null);
    }

    private static Optional<ChatCompletion.Choice> firstChoice(final ChatCompletion response) {
        final List<ChatCompletion.Choice> choices = response.choices().orElse(List.of());
        return choices.isEmpty() ? Optional.empty() : Optional.of(choices.get(0));
    }

    private static FinishReason mapFinishReason(final String wireValue) {
        return switch (wireValue) {
            case "stop" -> FinishReason.STOP;
            case "length" -> FinishReason.LENGTH;
            case "content_filter" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }
}
