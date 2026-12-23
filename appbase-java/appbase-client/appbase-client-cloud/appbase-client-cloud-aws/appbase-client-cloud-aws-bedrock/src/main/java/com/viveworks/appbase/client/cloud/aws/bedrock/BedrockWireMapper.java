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

package com.viveworks.appbase.client.cloud.aws.bedrock;

import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamRequest;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;
import software.amazon.awssdk.services.bedrockruntime.model.SystemContentBlock;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps the provider-neutral chat contract onto AWS Bedrock's Converse wire shape. The Converse
 * API itself has no system-role message: a {@link ChatRole#SYSTEM} entry maps to
 * {@link ConverseRequest.Builder#system}, every other entry to {@link ConverseRequest.Builder#messages}
 * -- there is no {@code ConversationRole} value for it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class BedrockWireMapper {

    private BedrockWireMapper() {
    }

    static ConverseRequest toConverseRequest(final ChatRequest request, final int maxOutputTokens) {
        return ConverseRequest.builder()
                .modelId(request.model())
                .system(toSystemBlocks(request.messages()))
                .messages(toMessages(request.messages()))
                .inferenceConfig(config -> config.maxTokens(maxOutputTokens))
                .build();
    }

    static ConverseStreamRequest toConverseStreamRequest(final ChatRequest request,
                                                          final int maxOutputTokens)
    {
        return ConverseStreamRequest.builder()
                .modelId(request.model())
                .system(toSystemBlocks(request.messages()))
                .messages(toMessages(request.messages()))
                .inferenceConfig(config -> config.maxTokens(maxOutputTokens))
                .build();
    }

    private static List<SystemContentBlock> toSystemBlocks(final List<ChatMessage> messages) {
        final List<SystemContentBlock> blocks = new ArrayList<>();
        for (final ChatMessage message : messages) {
            if (message.role() == ChatRole.SYSTEM) {
                blocks.add(SystemContentBlock.fromText(message.content()));
            }
        }
        return blocks;
    }

    private static List<Message> toMessages(final List<ChatMessage> messages) {
        final List<Message> mapped = new ArrayList<>();
        for (final ChatMessage message : messages) {
            if (message.role() != ChatRole.SYSTEM) {
                mapped.add(Message.builder()
                        .role(toConversationRole(message.role()))
                        .content(ContentBlock.fromText(message.content()))
                        .build());
            }
        }
        return mapped;
    }

    private static ConversationRole toConversationRole(final ChatRole role) {
        return switch (role) {
            case USER -> ConversationRole.USER;
            case ASSISTANT -> ConversationRole.ASSISTANT;
            case SYSTEM -> throw new IllegalArgumentException(
                    "SYSTEM has no ConversationRole; filter it into the system block first");
        };
    }

    static FinishReason toFinishReason(final StopReason stopReason) {
        if (stopReason == null) {
            return FinishReason.OTHER;
        }
        return switch (stopReason) {
            case END_TURN, STOP_SEQUENCE -> FinishReason.STOP;
            case MAX_TOKENS -> FinishReason.LENGTH;
            case CONTENT_FILTERED, GUARDRAIL_INTERVENED -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }

    static TokenUsage toUsage(final software.amazon.awssdk.services.bedrockruntime.model.TokenUsage usage) {
        if (usage == null || usage.inputTokens() == null || usage.outputTokens() == null) {
            return null;
        }
        return new TokenUsage(usage.inputTokens(), usage.outputTokens());
    }
}
