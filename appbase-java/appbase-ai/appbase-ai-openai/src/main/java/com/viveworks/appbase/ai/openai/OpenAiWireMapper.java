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

import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionStreamOptions;
import com.openai.models.completions.CompletionUsage;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;

import java.util.List;
import java.util.Map;

/**
 * Shared reactive/blocking neutral-to-SDK wire mapping.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class OpenAiWireMapper {

    private OpenAiWireMapper() {
    }

    static ChatCompletionCreateParams toParams(
            final ChatRequest request,
            final String model,
            final long maxOutputTokens,
            final boolean streaming)
    {
        final ChatCompletionCreateParams.Builder builder = ChatCompletionCreateParams.builder()
                .model(model)
                .maxCompletionTokens(maxOutputTokens);
        for (ChatMessage message : request.messages()) {
            if (message.role() == ChatRole.SYSTEM) {
                builder.addSystemMessage(message.content());
            } else if (message.role() == ChatRole.USER) {
                builder.addUserMessage(message.content());
            } else {
                builder.addAssistantMessage(message.content());
            }
        }
        if (streaming) {
            builder.streamOptions(ChatCompletionStreamOptions.builder().includeUsage(true).build());
        }
        return builder.build();
    }

    static ChatResponse toResponse(final ChatRequest request, final ChatCompletion completion) {
        final List<ChatCompletion.Choice> choices = completion.choicesOrThrow();
        if (choices.size() != 1) {
            throw new IllegalStateException("OpenAI returned an invalid choice count");
        }
        final ChatCompletion.Choice choice = choices.getFirst();
        final String content = choice.messageOrThrow().content()
                .orElseThrow(() -> new IllegalStateException("OpenAI returned no content"));
        return new ChatResponse(request.requestId(),
                new ChatMessage(ChatRole.ASSISTANT, content, Map.of()),
                finishReason(choice.finishReasonOrThrow().value()),
                tokenUsage(completion.usageOrThrow()), Map.of());
    }

    static TokenUsage tokenUsage(final CompletionUsage usage) {
        final long input = usage.promptTokens()
                .orElseThrow(() -> new IllegalStateException("OpenAI returned no input usage"));
        final long output = usage.completionTokens()
                .orElseThrow(() -> new IllegalStateException("OpenAI returned no output usage"));
        return new TokenUsage(input, output);
    }

    static FinishReason finishReason(final ChatCompletion.Choice.FinishReason.Value value) {
        return switch (value) {
            case STOP -> FinishReason.STOP;
            case LENGTH -> FinishReason.LENGTH;
            case CONTENT_FILTER -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }
}
