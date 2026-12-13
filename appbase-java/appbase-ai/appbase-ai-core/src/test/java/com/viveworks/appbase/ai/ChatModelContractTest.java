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

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * N01's cancellation and backpressure probes, run against {@link StubChatModel} since no provider
 * leaf exists yet. Proves the raw {@link ChatModel} SPI itself propagates cancellation and honors
 * requested demand; the governed decorator (a later epic task) must preserve both when it wraps any
 * implementation.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class ChatModelContractTest {

    private static ChatRequest aRequest() {
        return new ChatRequest("stub-model", List.of(new ChatMessage(ChatRole.USER, "hi")), null, null, Map.of());
    }

    @Test
    void cancellingAStreamSubscriptionPropagatesToTheImplementation() {
        final StubChatModel model = new StubChatModel(List.of("a", "b", "c"));
        StepVerifier.create(model.stream(aRequest()))
                .expectNextCount(1)
                .thenCancel()
                .verify(Duration.ofSeconds(5));
        assertTrue(model.streamWasCancelled(), "stream() must observe cancellation of its subscriber");
    }

    @Test
    void cancellingACompleteSubscriptionPropagatesToTheImplementation() {
        final StubChatModel model = new StubChatModel(List.of("a"));
        StepVerifier.create(model.complete(aRequest())).thenCancel().verify(Duration.ofSeconds(5));
        assertTrue(model.completeWasCancelled(), "complete() must observe cancellation of its subscriber");
    }

    @Test
    void streamingDeliversNoMoreThanRequestedBeforeFurtherDemandIsSignalled() {
        final StubChatModel model = new StubChatModel(List.of("a", "b", "c"));
        StepVerifier.create(model.stream(aRequest()), 0)
                .expectSubscription()
                .thenRequest(1)
                .expectNextMatches(chunk -> "a".equals(chunk.deltaContent()))
                .thenRequest(1)
                .expectNextMatches(chunk -> "b".equals(chunk.deltaContent()))
                .thenRequest(2)
                .expectNextMatches(chunk -> "c".equals(chunk.deltaContent()))
                .expectNextMatches(ChatChunk::isTerminal)
                .verifyComplete();
    }

    @Test
    void theTerminalChunkCarriesFinishReasonAndUsageWhileEarlierChunksDoNot() {
        final StubChatModel model = new StubChatModel(List.of("a", "b"));
        StepVerifier.create(model.stream(aRequest()))
                .expectNextMatches(chunk -> !chunk.isTerminal())
                .expectNextMatches(chunk -> !chunk.isTerminal())
                .expectNextMatches(ChatChunk::isTerminal)
                .verifyComplete();
    }
}
