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

import com.google.genai.types.Candidate;
import com.google.genai.types.Content;
import com.google.genai.types.GenerateContentConfig;
import com.google.genai.types.GenerateContentResponse;
import com.google.genai.types.Part;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Maps the provider-neutral chat contract onto the Google Gen AI SDK's wire shape. Gemini has no
 * dedicated system-role message the way Bedrock's Converse API does either: a {@link ChatRole#SYSTEM}
 * entry maps to {@link GenerateContentConfig.Builder#systemInstruction}, every other entry to the
 * {@code contents} list (role {@code "user"} or {@code "model"} -- Gemini's own terms, {@code
 * "model"} standing in for {@link ChatRole#ASSISTANT}).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class VertexAiWireMapper {

    private VertexAiWireMapper() {
    }

    static List<Content> toContents(final ChatRequest request) {
        final List<Content> contents = new ArrayList<>();
        for (final ChatMessage message : request.messages()) {
            if (message.role() != ChatRole.SYSTEM) {
                contents.add(Content.builder()
                        .role(toRole(message.role()))
                        .parts(Part.fromText(message.content()))
                        .build());
            }
        }
        return contents;
    }

    static GenerateContentConfig toConfig(final ChatRequest request, final int maxOutputTokens) {
        final GenerateContentConfig.Builder builder = GenerateContentConfig.builder()
                .maxOutputTokens(maxOutputTokens);
        final List<Part> systemParts = new ArrayList<>();
        for (final ChatMessage message : request.messages()) {
            if (message.role() == ChatRole.SYSTEM) {
                systemParts.add(Part.fromText(message.content()));
            }
        }
        if (!systemParts.isEmpty()) {
            builder.systemInstruction(Content.builder().parts(systemParts).build());
        }
        return builder.build();
    }

    private static String toRole(final ChatRole role) {
        return switch (role) {
            case USER -> "user";
            case ASSISTANT -> "model";
            case SYSTEM -> throw new IllegalArgumentException(
                    "SYSTEM has no genai content role; filter it into systemInstruction first");
        };
    }

    /**
     * Returns the first candidate's finish reason, present only once the model has actually
     * stopped -- absent on an intermediate streaming response.
     */
    static Optional<FinishReason> toFinishReason(final GenerateContentResponse response) {
        return firstCandidate(response).flatMap(Candidate::finishReason).map(VertexAiWireMapper::mapFinishReason);
    }

    private static Optional<Candidate> firstCandidate(final GenerateContentResponse response) {
        return response.candidates().flatMap(candidates ->
                candidates.isEmpty() ? Optional.empty() : Optional.of(candidates.get(0)));
    }

    private static FinishReason mapFinishReason(final com.google.genai.types.FinishReason reason) {
        return switch (reason.knownEnum()) {
            case STOP -> FinishReason.STOP;
            case MAX_TOKENS -> FinishReason.LENGTH;
            case SAFETY, RECITATION, PROHIBITED_CONTENT, BLOCKLIST, SPII, MODEL_ARMOR,
                    IMAGE_SAFETY, IMAGE_PROHIBITED_CONTENT, IMAGE_RECITATION -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.OTHER;
        };
    }

    /** Returns usage once both counters are reported, {@code null} otherwise (never guessed). */
    static TokenUsage toUsage(final GenerateContentResponse response) {
        return response.usageMetadata()
                .flatMap(usage -> usage.promptTokenCount().flatMap(prompt ->
                        usage.candidatesTokenCount().map(candidates -> new TokenUsage(prompt, candidates))))
                .orElse(null);
    }
}
