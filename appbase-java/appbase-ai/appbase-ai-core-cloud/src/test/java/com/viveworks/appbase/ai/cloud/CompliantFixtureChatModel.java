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
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A model that honors the Cloud-to-AI boundary exactly as N02-N04 are meant to: acquires its
 * client only through {@link AiCloudClientScope}, once per call, and translates a Cloud-layer
 * failure through {@link CloudToAiFailureTranslator} rather than letting it propagate raw. Used
 * both as this module's own proof that {@link com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest}
 * passes a compliant implementation, and as the worked example a real leaf follows.
 *
 * @author Navaneeth Mysore G
 */
final class CompliantFixtureChatModel implements ChatModel {

    private final AiCloudClientScope<String> scope;

    CompliantFixtureChatModel(final AiCloudClientScope<String> scope) {
        this.scope = scope;
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return new ChatModelCapabilities(
                "fixture", "fixture-model", Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        return Mono.defer(() -> {
            try {
                final String client = scope.acquireClient();
                return Mono.just(new ChatResponse(
                        request.requestId(),
                        new ChatMessage(ChatRole.ASSISTANT, "ok:" + client, Map.of()),
                        FinishReason.STOP,
                        new TokenUsage(1, 1),
                        Map.of()));
            } catch (CloudClientException cloudFailure) {
                return Mono.error(translate());
            }
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            try {
                final String client = scope.acquireClient();
                return Flux.just(new ChatChunk(
                        request.requestId(), 0, "ok:" + client,
                        Optional.of(FinishReason.STOP), Optional.of(new TokenUsage(1, 1)), Map.of()));
            } catch (CloudClientException cloudFailure) {
                return Flux.error(translate());
            }
        });
    }

    private static RuntimeException translate() {
        return CloudToAiFailureTranslator.toProviderException(
                "fixture", ChatErrorCode.PROVIDER_UNAVAILABLE, CloudRetryClassification.RETRYABLE_TRANSIENT);
    }
}
