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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

/**
 * Deliberately skips {@link CloudToAiFailureTranslator} and lets the raw
 * {@link com.viveworks.appbase.client.cloud.core.error.CloudClientException} propagate straight
 * out of {@link #complete}/{@link #stream} -- exactly the "no translation at all" leak a real
 * leaf must not ship. Used only by this module's own mutation test proving
 * {@link com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest}'s shared assertion
 * actually rejects this, not merely that it accepts the compliant fixture.
 *
 * @author Navaneeth Mysore G
 */
final class LeakyFixtureChatModel implements ChatModel {

    private final AiCloudClientScope<String> scope;

    LeakyFixtureChatModel(final AiCloudClientScope<String> scope) {
        this.scope = scope;
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return new ChatModelCapabilities(
                "fixture", "fixture-model", Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        // No try/catch around acquireClient(): a thrown CloudClientException propagates as-is
        // through Mono.defer's own exception-to-onError conversion, raw and untranslated.
        return Mono.defer(() -> {
            final String client = scope.acquireClient();
            return Mono.just(new ChatResponse(
                    request.requestId(),
                    new ChatMessage(ChatRole.ASSISTANT, "ok:" + client, Map.of()),
                    FinishReason.STOP,
                    new TokenUsage(1, 1),
                    Map.of()));
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return complete(request).then(Mono.<ChatChunk>empty()).flux();
    }
}
