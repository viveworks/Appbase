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

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * An immutable, provider-neutral chat completion request.
 *
 * <p>This record enforces only structural, always-on invariants (non-blank model identifier,
 * a non-empty and bounded message list, parameters within their defined ranges, metadata bounded
 * in both entry count and per-entry size). It never redacts, authorizes budget, or applies any
 * other policy-level governance rule; those are the governed decorator's job (a later epic task),
 * composed around a raw {@link ChatModel} and never bypassable by any of {@code complete},
 * {@code stream}, cancellation, or error paths.
 *
 * @param model            a provider-neutral model identifier (e.g. {@code "gpt-4o"},
 *                         {@code "claude-opus-5-5"}); never blank
 * @param messages         the conversation so far, oldest first; never empty, never larger than
 *                         {@link #MAX_MESSAGES}
 * @param maxOutputTokens  a cap on generated tokens, or {@code null} to use the provider leaf's own
 *                         default; if present, strictly positive and at most {@link #MAX_OUTPUT_TOKENS_CEILING}
 * @param temperature      sampling temperature, or {@code null} to use the provider leaf's own default;
 *                         if present, within {@code [0.0, 2.0]}
 * @param metadata         caller-supplied, provider-neutral metadata (e.g. a tenant or trace tag);
 *                         never more than {@link #MAX_METADATA_ENTRIES} entries, each key and value
 *                         at most {@link #MAX_METADATA_VALUE_LENGTH} characters
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record ChatRequest(
        String model,
        List<ChatMessage> messages,
        Integer maxOutputTokens,
        Double temperature,
        Map<String, String> metadata) {

    /** The maximum number of {@link ChatMessage}s one request may carry. */
    public static final int MAX_MESSAGES = 500;

    /** The maximum value a non-null {@link #maxOutputTokens} may hold. */
    public static final int MAX_OUTPUT_TOKENS_CEILING = 100_000;

    /** The maximum number of entries a non-null {@link #metadata} map may hold. */
    public static final int MAX_METADATA_ENTRIES = 32;

    /** The maximum length, in characters, of any single {@link #metadata} key or value. */
    public static final int MAX_METADATA_VALUE_LENGTH = 4_096;

    public ChatRequest {
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(messages, "messages must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");

        if (model.isBlank()) {
            throw new ChatValidationException("model", "must not be blank");
        }
        if (messages.isEmpty()) {
            throw new ChatValidationException("messages", "must not be empty");
        }
        if (messages.size() > MAX_MESSAGES) {
            throw new ChatValidationException(
                    "messages", "must not exceed " + MAX_MESSAGES + " entries, was " + messages.size());
        }
        if (maxOutputTokens != null) {
            if (maxOutputTokens <= 0) {
                throw new ChatValidationException("maxOutputTokens", "must be strictly positive when present");
            }
            if (maxOutputTokens > MAX_OUTPUT_TOKENS_CEILING) {
                throw new ChatValidationException(
                        "maxOutputTokens", "must not exceed " + MAX_OUTPUT_TOKENS_CEILING);
            }
        }
        if (temperature != null && (temperature < 0.0 || temperature > 2.0)) {
            throw new ChatValidationException("temperature", "must be within [0.0, 2.0] when present");
        }
        if (metadata.size() > MAX_METADATA_ENTRIES) {
            throw new ChatValidationException(
                    "metadata", "must not exceed " + MAX_METADATA_ENTRIES + " entries, was " + metadata.size());
        }
        for (final Map.Entry<String, String> entry : metadata.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new ChatValidationException("metadata", "keys and values must not be null");
            }
            if (entry.getKey().length() > MAX_METADATA_VALUE_LENGTH
                    || entry.getValue().length() > MAX_METADATA_VALUE_LENGTH) {
                throw new ChatValidationException(
                        "metadata", "each key and value must not exceed " + MAX_METADATA_VALUE_LENGTH
                                + " characters");
            }
        }

        messages = List.copyOf(messages);
        metadata = Map.copyOf(metadata);
    }
}
