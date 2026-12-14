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

import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;

/**
 * A bounded per-call deadline every leaf applies to its own provider call, rather than each leaf
 * inventing its own timeout/cancellation handling (Plan N01: "define AI-side adapters for ...
 * deadline/cancellation"). Backed by {@link Mono#timeout(Duration)}/{@link Flux#timeout(Duration)}:
 * Reactor's own timeout operator both bounds the call's duration AND cancels the upstream
 * subscription on expiry, which is exactly the "deadline" and "cancellation" halves of the AC in
 * one mechanism -- a leaf's streaming {@code stream()} call is cancelled at the provider SDK level
 * (the upstream {@code Flux}/event-stream subscription) the moment the deadline elapses, not just
 * abandoned locally.
 *
 * <p>Deliberately NOT a leaf-owned retry/backoff mechanism: this type only bounds one call's
 * duration. Retry across calls is {@link com.viveworks.appbase.client.cloud.core.retry.CloudRetrySpecs}'s
 * job (the "leaf-owned retry stacks" the N01 AC prohibits), composed around this deadline by the
 * leaf, not inside it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AiCloudCallDeadline {

    /** Smallest allowed deadline -- a zero or negative deadline can never observe a result. */
    public static final Duration MIN = Duration.ofMillis(1);

    /** Largest allowed deadline -- a provider-neutral ceiling bounding a single call, not a session. */
    public static final Duration MAX = Duration.ofMinutes(30);

    private final Duration timeout;

    private AiCloudCallDeadline(final Duration timeout) {
        this.timeout = timeout;
    }

    /**
     * Creates a validated deadline.
     *
     * @param timeout a duration in {@code [MIN, MAX]}
     * @return a validated deadline
     * @throws IllegalArgumentException if {@code timeout} is outside {@code [MIN, MAX]}
     */
    public static AiCloudCallDeadline of(final Duration timeout) {
        AppbaseUtil.notNull(timeout, "timeout");
        if (timeout.compareTo(MIN) < 0 || timeout.compareTo(MAX) > 0) {
            throw new IllegalArgumentException(
                    "timeout must be between " + MIN + " and " + MAX + " inclusive, was " + timeout);
        }
        return new AiCloudCallDeadline(timeout);
    }

    /**
     * Returns the bounded timeout this deadline applies.
     *
     * @return the bounded timeout
     */
    public Duration timeout() {
        return timeout;
    }

    /**
     * Applies this deadline to a terminal call, cancelling the upstream subscription on expiry.
     *
     * @param mono the call to bound
     * @param <T> the call's result type
     * @return a publisher bounded by this deadline
     */
    public <T> Mono<T> apply(final Mono<T> mono) {
        AppbaseUtil.notNull(mono, "mono");
        return mono.timeout(timeout);
    }

    /**
     * Applies this deadline to a streaming call, cancelling the upstream subscription (and so the
     * underlying provider event-stream) on expiry.
     *
     * @param flux the call to bound
     * @param <T> the call's element type
     * @return a publisher bounded by this deadline
     */
    public <T> Flux<T> apply(final Flux<T> flux) {
        AppbaseUtil.notNull(flux, "flux");
        return flux.timeout(timeout);
    }

    @Override
    public String toString() {
        return "AiCloudCallDeadline{timeout=" + timeout + '}';
    }
}
