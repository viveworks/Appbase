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

package com.viveworks.appbase.ai.conformance;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.Usage;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Runs {@link ChatModelConformanceKit} against a hand-built stub, not a real provider leaf: proof
 * that the kit's own assertions are internally coherent (pass for a well-behaved implementation)
 * before any leaf exists to run it against for real.
 */
class ChatModelConformanceKitSelfTest extends ChatModelConformanceKit {

    @Override
    protected ChatModel modelFor(final ConformanceScenario scenario) {
        return switch (scenario) {
            case SUCCESSFUL_COMPLETE -> new StubModel(Mono.just(aResponse()), Flux.empty());
            case SUCCESSFUL_STREAM -> new StubModel(Mono.empty(), aChunkStream());
            case MALFORMED_RESPONSE -> new StubModel(
                    Mono.error(new ChatProviderException(
                            "self-test", "MALFORMED_RESPONSE", "could not parse response", false)),
                    Flux.empty());
            case THROTTLED -> new StubModel(
                    Mono.error(new ChatProviderException("self-test", "THROTTLED", "rate limited", true)),
                    Flux.empty());
            case AUTH_FAILURE -> new StubModel(
                    Mono.error(new ChatProviderException("self-test", "AUTH", "invalid credential", false)),
                    Flux.empty());
            case TIMEOUT -> new StubModel(
                    Mono.error(new ChatProviderException("self-test", "TIMEOUT", "deadline exceeded", true)),
                    Flux.empty());
            case CANCELLATION -> new StubModel(Mono.never(), Flux.never());
            default -> throw new IllegalStateException("unreachable: " + scenario);
        };
    }

    @Override
    protected ChatRequest conformanceRequest() {
        return new ChatRequest(
                "stub-model", List.of(new ChatMessage(ChatRole.USER, "hi")), null, null, Map.of());
    }

    private static ChatResponse aResponse() {
        return new ChatResponse(
                new ChatMessage(ChatRole.ASSISTANT, "ok"),
                FinishReason.STOP,
                new Usage(5, 5, 10, new BigDecimal("0.01")));
    }

    private static Flux<ChatChunk> aChunkStream() {
        final ChatChunk first = new ChatChunk("partial", null, null);
        final ChatChunk terminal = new ChatChunk("", FinishReason.STOP, new Usage(5, 5, 10, new BigDecimal("0.01")));
        return Flux.just(first, terminal);
    }

    /** A minimal {@link ChatModel} stub whose publishers are fixed per scenario. */
    private static final class StubModel implements ChatModel {

        private final Mono<ChatResponse> completeResult;
        private final Flux<ChatChunk> streamResult;

        StubModel(final Mono<ChatResponse> completeResult, final Flux<ChatChunk> streamResult) {
            this.completeResult = completeResult;
            this.streamResult = streamResult;
        }

        @Override
        public ChatModelCapabilities capabilities() {
            return new ChatModelCapabilities("self-test", true, 128_000, Set.of(ChatRole.values()));
        }

        @Override
        public Mono<ChatResponse> complete(final ChatRequest request) {
            return completeResult;
        }

        @Override
        public Flux<ChatChunk> stream(final ChatRequest request) {
            return streamResult;
        }
    }
}
