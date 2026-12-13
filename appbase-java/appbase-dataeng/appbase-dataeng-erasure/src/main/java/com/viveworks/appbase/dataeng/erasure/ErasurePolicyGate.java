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

package com.viveworks.appbase.dataeng.erasure;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

/**
 * Single fail-closed ERASURE policy seam with normalized failure behavior.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ErasurePolicyGate {
    private ErasurePolicyGate() {
    }

    /**
     * Evaluates exactly one policy under a bounded, normalized failure surface.
     *
     * @param policy policy provider
     * @param request immutable erasure request
     * @param timeout maximum policy duration
     * @return one complete policy decision or a uniform rejection
     */
    public static Mono<ErasurePolicyDecision> evaluate(
            final ErasurePolicy policy,
            final ErasureRequest request,
            final Duration timeout)
    {
        if (policy == null || timeout == null || timeout.isNegative() || timeout.isZero()) {
            return Mono.error(new ErasureAuthorizationException());
        }
        return Mono.defer(() -> Objects.requireNonNull(policy.evaluateErasure(request)))
                .switchIfEmpty(Mono.error(new ErasureAuthorizationException()))
                .timeout(timeout)
                .onErrorMap(error -> error instanceof ErasureAuthorizationException ?
                        error : new ErasureAuthorizationException());
    }
}
