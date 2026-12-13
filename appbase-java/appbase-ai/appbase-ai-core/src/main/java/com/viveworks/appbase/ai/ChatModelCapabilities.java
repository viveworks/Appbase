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

import java.util.Objects;
import java.util.Set;

/**
 * What a particular {@link ChatModel} implementation supports, discoverable without issuing a call.
 *
 * @param providerName      a short, stable provider identifier, e.g. {@code "openai"} or {@code "anthropic"}
 * @param supportsStreaming whether {@link ChatModel#stream(ChatRequest)} is backed by true incremental
 *                         delivery rather than a single buffered chunk
 * @param maxContextTokens the provider-advertised context window, in tokens
 * @param supportedRoles   the {@link ChatRole} values this implementation accepts in a request message
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record ChatModelCapabilities(
        String providerName, boolean supportsStreaming, long maxContextTokens, Set<ChatRole> supportedRoles) {

    public ChatModelCapabilities {
        Objects.requireNonNull(providerName, "providerName must not be null");
        Objects.requireNonNull(supportedRoles, "supportedRoles must not be null");
        if (providerName.isBlank()) {
            throw new ChatValidationException("providerName", "must not be blank");
        }
        if (maxContextTokens <= 0) {
            throw new ChatValidationException("maxContextTokens", "must be strictly positive");
        }
        if (supportedRoles.isEmpty()) {
            throw new ChatValidationException("supportedRoles", "must not be empty");
        }
        supportedRoles = Set.copyOf(supportedRoles);
    }
}
