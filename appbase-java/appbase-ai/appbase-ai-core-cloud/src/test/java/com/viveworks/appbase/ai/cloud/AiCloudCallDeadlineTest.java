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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

class AiCloudCallDeadlineTest {

    @Test
    void ofAcceptsABoundedDuration() {
        Assertions.assertEquals(Duration.ofSeconds(5), AiCloudCallDeadline.of(Duration.ofSeconds(5)).timeout());
    }

    @Test
    void ofRejectsAZeroOrNegativeDuration() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> AiCloudCallDeadline.of(Duration.ZERO));
        Assertions.assertThrows(IllegalArgumentException.class, () -> AiCloudCallDeadline.of(Duration.ofSeconds(-1)));
    }

    @Test
    void ofRejectsADurationAboveTheMax() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> AiCloudCallDeadline.of(AiCloudCallDeadline.MAX.plusMillis(1)));
    }

    @Test
    void ofAcceptsTheExactBounds() {
        Assertions.assertDoesNotThrow(() -> AiCloudCallDeadline.of(AiCloudCallDeadline.MIN));
        Assertions.assertDoesNotThrow(() -> AiCloudCallDeadline.of(AiCloudCallDeadline.MAX));
    }

    @Test
    void ofRejectsANullDuration() {
        Assertions.assertThrows(RuntimeException.class, () -> AiCloudCallDeadline.of(null));
    }

    @Test
    void applyToMonoLetsAFastCallThrough() {
        final AiCloudCallDeadline deadline = AiCloudCallDeadline.of(Duration.ofSeconds(5));
        StepVerifier.create(deadline.apply(Mono.just("ok")))
                .expectNext("ok")
                .verifyComplete();
    }

    @Test
    void applyToMonoTimesOutAndCancelsASlowCall() {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AiCloudCallDeadline deadline = AiCloudCallDeadline.of(Duration.ofSeconds(1));

        StepVerifier.withVirtualTime(() -> deadline.apply(
                        Mono.just("late")
                                .delayElement(Duration.ofSeconds(10))
                                .doOnCancel(() -> cancelled.set(true))))
                .thenAwait(Duration.ofSeconds(2))
                .expectError(TimeoutException.class)
                .verify();

        Assertions.assertTrue(cancelled.get(),
                "a deadline-expired call must cancel its upstream, not merely stop waiting locally");
    }

    @Test
    void applyToFluxTimesOutAndCancelsASlowStream() {
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final AiCloudCallDeadline deadline = AiCloudCallDeadline.of(Duration.ofSeconds(1));

        StepVerifier.withVirtualTime(() -> deadline.apply(
                        Flux.just("chunk")
                                .delayElements(Duration.ofSeconds(10))
                                .doOnCancel(() -> cancelled.set(true))))
                .thenAwait(Duration.ofSeconds(2))
                .expectError(TimeoutException.class)
                .verify();

        Assertions.assertTrue(cancelled.get(),
                "a deadline-expired stream must cancel its upstream event-stream subscription");
    }

    @Test
    void applyToMonoFailsClosedOnANullMono() {
        final AiCloudCallDeadline deadline = AiCloudCallDeadline.of(Duration.ofSeconds(1));
        Assertions.assertThrows(RuntimeException.class, () -> deadline.apply((Mono<String>) null));
    }

    @Test
    void applyToFluxFailsClosedOnANullFlux() {
        final AiCloudCallDeadline deadline = AiCloudCallDeadline.of(Duration.ofSeconds(1));
        Assertions.assertThrows(RuntimeException.class, () -> deadline.apply((Flux<String>) null));
    }
}
