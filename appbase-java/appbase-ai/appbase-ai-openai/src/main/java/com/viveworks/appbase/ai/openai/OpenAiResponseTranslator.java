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
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.Usage;

import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.completions.CompletionUsage;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Translates the official {@code openai-java} SDK's non-streaming chat-completion response back
 * into {@link ChatResponse}. Every accessor this class calls ({@code choices()},
 * {@code Choice.message()}, {@code ChatCompletionMessage.content()}, {@code Choice.finishReason()},
 * the {@code FinishReason} constants, and {@code usage()}/{@code CompletionUsage}'s token accessors)
 * was read verbatim from the {@code openai-java:4.42.0} source at its pinned tag, not assumed.
 *
 * <p>Deliberately out of scope here: {@code CompletionUsage} carries no dollar cost, only token
 * counts, so every {@link ChatResponse} this class produces carries {@link BigDecimal#ZERO} for
 * {@code costUsd}. Pricing a token count into a dollar figure is a separate concern this leaf does
 * not yet implement.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class OpenAiResponseTranslator {

    private OpenAiResponseTranslator() {
    }

    /**
     * Translates {@code wireResponse} into a provider-neutral {@link ChatResponse}, or fails closed
     * with a {@link ChatProviderException} ({@code MALFORMED_RESPONSE}, not retryable) if it is
     * missing a choice, usage, or non-blank assistant text, or carries a finish reason this leaf
     * does not yet support (such as a tool-call finish reason: this leaf never offers tools, so one
     * would itself be a malformed response).
     *
     * @param providerName the provider identifier to stamp onto any {@link ChatProviderException}
     * @param wireResponse the SDK's response to translate
     * @return the translated, provider-neutral response
     */
    public static ChatResponse toChatResponse(final String providerName, final ChatCompletion wireResponse) {
        Objects.requireNonNull(providerName, "providerName must not be null");
        Objects.requireNonNull(wireResponse, "wireResponse must not be null");

        final List<ChatCompletion.Choice> choices = wireResponse.choices();
        if (choices.isEmpty()) {
            throw malformed(providerName, "response had no choices");
        }
        final ChatCompletion.Choice choice = choices.get(0);

        final Optional<String> content = choice.message().content();
        if (content.isEmpty() || content.get().isBlank()) {
            throw malformed(providerName, "assistant message had no non-blank text content");
        }
        final ChatMessage message = new ChatMessage(ChatRole.ASSISTANT, content.get());

        final FinishReason finishReason = toFinishReason(providerName, choice.finishReason());
        final Usage usage = toUsage(providerName, wireResponse.usage());
        return new ChatResponse(message, finishReason, usage);
    }

    private static FinishReason toFinishReason(
            final String providerName, final ChatCompletion.Choice.FinishReason wireReason) {
        if (ChatCompletion.Choice.FinishReason.STOP.equals(wireReason)) {
            return FinishReason.STOP;
        }
        if (ChatCompletion.Choice.FinishReason.LENGTH.equals(wireReason)) {
            return FinishReason.LENGTH;
        }
        if (ChatCompletion.Choice.FinishReason.CONTENT_FILTER.equals(wireReason)) {
            return FinishReason.CONTENT_FILTER;
        }
        throw malformed(providerName, "unsupported finish reason: " + wireReason);
    }

    private static Usage toUsage(final String providerName, final Optional<CompletionUsage> wireUsage) {
        if (wireUsage.isEmpty()) {
            throw malformed(providerName, "response had no usage");
        }
        final CompletionUsage usage = wireUsage.get();
        return new Usage(
                usage.promptTokens(), usage.completionTokens(), usage.totalTokens(), BigDecimal.ZERO);
    }

    private static ChatProviderException malformed(final String providerName, final String message) {
        return new ChatProviderException(providerName, "MALFORMED_RESPONSE", message, false);
    }
}
