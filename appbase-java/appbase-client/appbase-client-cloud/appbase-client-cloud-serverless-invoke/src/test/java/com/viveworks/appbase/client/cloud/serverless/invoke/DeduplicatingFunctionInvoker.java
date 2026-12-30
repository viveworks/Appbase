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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A second, dedicated "fake target" fixture {@link SequencedFunctionInvokerTest} uses to prove the
 * idempotency-key target-deduplication prerequisite operationally: {@link
 * AbstractSequencedFunctionInvoker} propagates the same idempotency-key value to {@link #dispatch}
 * on every attempt, but only the target itself can decide what that makes safe. This fixture
 * models both the deduplicating target the merged Plan's retry exception relies on (constructed
 * with {@code supportsDeduplication = true}: a repeated key never causes a second real effect) and
 * the honest alternative (constructed with {@code false}: a target that cannot prove deduplication
 * fails closed on a repeated key rather than silently risking a duplicate real effect).
 */
final class DeduplicatingFunctionInvoker extends AbstractSequencedFunctionInvoker {

    private final boolean supportsDeduplication;
    private final Map<String, DispatchOutcome> deduplicatedOutcomes = new ConcurrentHashMap<>();
    private final Set<String> seenKeysWithoutDeduplication = ConcurrentHashMap.newKeySet();
    private final AtomicInteger realEffectCount = new AtomicInteger();

    DeduplicatingFunctionInvoker(final boolean supportsDeduplication) {
        this.supportsDeduplication = supportsDeduplication;
    }

    @Override
    protected Mono<FunctionInvocationException> authorize(final FunctionRef ref, final Payload payload) {
        return Mono.empty();
    }

    @Override
    protected Mono<FunctionInvocationException> lookupClient(final FunctionRef ref, final Payload payload) {
        return Mono.empty();
    }

    @Override
    protected Mono<DispatchOutcome> dispatch(final FunctionRef ref, final Payload payload) {
        final Optional<String> key = payload.getIdempotencyKey();
        if (key.isEmpty()) {
            return Mono.just(performRealEffect());
        }
        if (supportsDeduplication) {
            return Mono.just(deduplicatedOutcomes.computeIfAbsent(key.get(), ignored -> performRealEffect()));
        }
        if (!seenKeysWithoutDeduplication.add(key.get())) {
            // cannot prove deduplication for this key: fail closed rather than silently risking a
            // second real provider-side effect for the same idempotency key.
            return Mono.error(new IllegalStateException(
                    "repeated idempotency key without a proven deduplication contract"));
        }
        return Mono.just(performRealEffect());
    }

    private DispatchOutcome performRealEffect() {
        return DispatchOutcome.accepted("req-" + realEffectCount.incrementAndGet());
    }

    int realEffectCount() {
        return realEffectCount.get();
    }
}
