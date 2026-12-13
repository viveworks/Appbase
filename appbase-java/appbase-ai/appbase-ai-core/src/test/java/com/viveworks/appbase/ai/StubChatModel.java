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

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A minimal, dependency-free {@link ChatModel} test double. Proves the SPI's reactive contract
 * (cancellation propagation, backpressure) is sound and testable with no provider leaf required;
 * leaf modules' own shared conformance kit (a later epic task) is a separate, published fixture.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
final class StubChatModel implements ChatModel {

    private final List<String> deltas;
    private final AtomicBoolean streamCancelled = new AtomicBoolean(false);
    private final AtomicBoolean completeCancelled = new AtomicBoolean(false);

    StubChatModel(final List<String> deltas) {
        this.deltas = List.copyOf(deltas);
    }

    boolean streamWasCancelled() {
        return streamCancelled.get();
    }

    boolean completeWasCancelled() {
        return completeCancelled.get();
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return new ChatModelCapabilities("stub", true, 128_000, Set.of(ChatRole.values()));
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        final ChatResponse response = new ChatResponse(
                new ChatMessage(ChatRole.ASSISTANT, String.join("", deltas)),
                FinishReason.STOP,
                new Usage(1, 1, 2, BigDecimal.ZERO));
        return Mono.just(response).doOnCancel(() -> completeCancelled.set(true));
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        final Flux<ChatChunk> body = Flux.fromIterable(deltas).map(delta -> new ChatChunk(delta, null, null));
        final ChatChunk terminal = new ChatChunk("", FinishReason.STOP, new Usage(1, 1, 2, BigDecimal.ZERO));
        return body.concatWith(Mono.just(terminal)).doOnCancel(() -> streamCancelled.set(true));
    }
}
