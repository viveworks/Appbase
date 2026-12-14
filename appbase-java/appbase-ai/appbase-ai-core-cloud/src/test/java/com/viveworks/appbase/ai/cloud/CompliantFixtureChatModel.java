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
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassifier;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A model that honors the Cloud-to-AI boundary exactly as N02-N04 are meant to: acquires its
 * client only through {@link AiCloudClientScope}, once per call, bounds every call with
 * {@link AiCloudCallDeadline}, and routes the resulting publisher through
 * {@link CloudToAiFailureTranslator#translating} -- covering a synchronous client-acquisition
 * throw (via {@code Mono.defer}/{@code Flux.defer}'s own exception-to-{@code onError}
 * conversion) and an asynchronous or mid-stream Cloud-layer failure (via {@code onErrorMap})
 * alike, rather than the incomplete synchronous-only {@code try/catch} round-1 review finding
 * H1 named. Used both as this module's own proof that
 * {@link com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest} passes a compliant
 * implementation, and as the worked example a real leaf follows.
 *
 * @author Navaneeth Mysore G
 */
final class CompliantFixtureChatModel implements ChatModel {

    private static final CloudRetryClassifier CLASSIFIER = cause -> CloudRetryClassification.RETRYABLE_TRANSIENT;

    private final AiCloudClientScope<FixtureProviderClient> scope;
    private final AiCloudCallDeadline deadline;

    CompliantFixtureChatModel(final AiCloudClientScope<FixtureProviderClient> scope, final AiCloudCallDeadline deadline) {
        this.scope = scope;
        this.deadline = deadline;
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return new ChatModelCapabilities(
                "fixture", "fixture-model", Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        final Mono<String> call = deadline.apply(Mono.defer(() -> scope.acquireClient().complete()));
        return CloudToAiFailureTranslator.translating(
                        call, "fixture", ChatErrorCode.PROVIDER_UNAVAILABLE, CLASSIFIER)
                .map(value -> new ChatResponse(
                        request.requestId(),
                        new ChatMessage(ChatRole.ASSISTANT, "ok:" + value, Map.of()),
                        FinishReason.STOP,
                        new TokenUsage(1, 1),
                        Map.of()));
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        final Flux<String> call = deadline.apply(Flux.defer(() -> scope.acquireClient().stream()));
        return CloudToAiFailureTranslator.translating(
                        call, "fixture", ChatErrorCode.PROVIDER_UNAVAILABLE, CLASSIFIER)
                .index()
                .map(indexed -> new ChatChunk(
                        request.requestId(), indexed.getT1(), "ok:" + indexed.getT2(),
                        Optional.of(FinishReason.STOP), Optional.of(new TokenUsage(1, 1)), Map.of()));
    }
}
