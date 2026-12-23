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

package com.viveworks.appbase.ai.anthropic;

import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.Usage;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;

import java.util.Map;

/**
 * Shared reactive/blocking neutral-to-SDK wire mapping.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class AnthropicWireMapper {

    private AnthropicWireMapper() {
    }

    static MessageCreateParams toParams(
            final ChatRequest request,
            final String model,
            final long maxOutputTokens)
    {
        final MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxOutputTokens);
        final StringBuilder system = new StringBuilder();
        for (ChatMessage message : request.messages()) {
            if (message.role() == ChatRole.SYSTEM) {
                if (!system.isEmpty()) {
                    system.append("\n\n");
                }
                system.append(message.content());
            } else if (message.role() == ChatRole.USER) {
                builder.addUserMessage(message.content());
            } else {
                builder.addAssistantMessage(message.content());
            }
        }
        if (!system.isEmpty()) {
            builder.system(system.toString());
        }
        return builder.build();
    }

    static ChatResponse toResponse(final ChatRequest request, final Message message) {
        final StringBuilder content = new StringBuilder();
        for (ContentBlock block : message.content()) {
            block.text().ifPresent(text -> content.append(text.text()));
        }
        if (content.isEmpty()) {
            throw new IllegalStateException("Anthropic returned no text content");
        }
        final StopReason stop = message.stopReason()
                .orElseThrow(() -> new IllegalStateException("Anthropic returned no stop reason"));
        return new ChatResponse(request.requestId(),
                new ChatMessage(ChatRole.ASSISTANT, content.toString(), Map.of()),
                finishReason(stop.value()), tokenUsage(message.usage()), Map.of());
    }

    static TokenUsage tokenUsage(final Usage usage) {
        return new TokenUsage(totalInputTokens(usage), usage.outputTokens());
    }

    static long totalInputTokens(final Usage usage) {
        return Math.addExact(usage.inputTokens(),
                Math.addExact(usage.cacheCreationInputTokens().orElse(0L),
                        usage.cacheReadInputTokens().orElse(0L)));
    }

    static FinishReason finishReason(final StopReason.Value value) {
        return switch (value) {
            case END_TURN, STOP_SEQUENCE -> FinishReason.STOP;
            case MAX_TOKENS -> FinishReason.LENGTH;
            case REFUSAL -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }
}
