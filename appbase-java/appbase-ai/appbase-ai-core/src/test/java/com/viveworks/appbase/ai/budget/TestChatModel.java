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

package com.viveworks.appbase.ai.budget;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A minimal {@link ChatModel} test double whose {@link #complete}/{@link #stream} publishers are
 * supplied per test, and which counts how many times each was ever subscribed to: {@link
 * BudgetingChatModelTest}'s proof that a refused reservation performs zero provider calls.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
final class TestChatModel implements ChatModel {

    private final Mono<ChatResponse> completeResult;
    private final Flux<ChatChunk> streamResult;
    private final AtomicInteger completeSubscriptions = new AtomicInteger();
    private final AtomicInteger streamSubscriptions = new AtomicInteger();

    TestChatModel(final Mono<ChatResponse> completeResult, final Flux<ChatChunk> streamResult) {
        this.completeResult = completeResult;
        this.streamResult = streamResult;
    }

    int completeSubscriptionCount() {
        return completeSubscriptions.get();
    }

    int streamSubscriptionCount() {
        return streamSubscriptions.get();
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return new ChatModelCapabilities("test", true, 128_000, Set.of(ChatRole.values()));
    }

    @Override
    public Mono<ChatResponse> complete(final ChatRequest request) {
        return Mono.defer(() -> {
            completeSubscriptions.incrementAndGet();
            return completeResult;
        });
    }

    @Override
    public Flux<ChatChunk> stream(final ChatRequest request) {
        return Flux.defer(() -> {
            streamSubscriptions.incrementAndGet();
            return streamResult;
        });
    }
}
