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

package com.viveworks.appbase.client.cloud.core.retry;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudRetrySpecsTest {

    @Test
    void retriesAClassifiedRetryableFailureUpToMaxAttemptsThenFailsWithTheOriginalError() {
        final AtomicInteger attempts = new AtomicInteger();
        final RuntimeException transient1 = new RuntimeException("transient failure");
        final CloudRetryClassifier alwaysTransient = throwable -> CloudRetryClassification.RETRYABLE_TRANSIENT;

        final Mono<String> operation = Mono.<String>defer(() -> {
            attempts.incrementAndGet();
            return Mono.error(transient1);
        }).retryWhen(CloudRetrySpecs.backoffWithClassification(
                alwaysTransient, 2, Duration.ofMillis(1), Duration.ofMillis(5), 0.0));

        StepVerifier.create(operation)
                .expectErrorMatches(e -> e == transient1)
                .verify(Duration.ofSeconds(5));

        Assertions.assertEquals(3, attempts.get(), "first try + 2 retries");
    }

    @Test
    void neverRetriesAClassifiedNonRetryableFailure() {
        final AtomicInteger attempts = new AtomicInteger();
        final RuntimeException permanent = new RuntimeException("permission denied");
        final CloudRetryClassifier alwaysNonRetryable = throwable -> CloudRetryClassification.NON_RETRYABLE;

        final Mono<String> operation = Mono.<String>defer(() -> {
            attempts.incrementAndGet();
            return Mono.error(permanent);
        }).retryWhen(CloudRetrySpecs.backoffWithClassification(
                alwaysNonRetryable, 5, Duration.ofMillis(1), Duration.ofMillis(5), 0.0));

        StepVerifier.create(operation)
                .expectErrorMatches(e -> e == permanent)
                .verify(Duration.ofSeconds(5));

        Assertions.assertEquals(1, attempts.get(), "a non-retryable classification must never be retried");
    }

    @Test
    void unknownClassificationIsAlsoNeverRetried() {
        final AtomicInteger attempts = new AtomicInteger();
        final CloudRetryClassifier alwaysUnknown = throwable -> CloudRetryClassification.UNKNOWN;

        final Mono<String> operation = Mono.<String>defer(() -> {
            attempts.incrementAndGet();
            return Mono.error(new RuntimeException("unclassified"));
        }).retryWhen(CloudRetrySpecs.backoffWithClassification(
                alwaysUnknown, 5, Duration.ofMillis(1), Duration.ofMillis(5), 0.0));

        StepVerifier.create(operation)
                .expectError()
                .verify(Duration.ofSeconds(5));

        Assertions.assertEquals(1, attempts.get(), "UNKNOWN must fail closed (never guessed retryable)");
    }

    /** H4: the real classifier, with a real InterruptedException -- not just the abstract NON_RETRYABLE case. */
    @Test
    void interruptedExceptionViaTheDefaultClassifierIsNeverRetried() {
        final AtomicInteger attempts = new AtomicInteger();

        final Mono<String> operation = Mono.<String>defer(() -> {
            attempts.incrementAndGet();
            return Mono.error(new InterruptedException("cancelled"));
        }).retryWhen(CloudRetrySpecs.backoffWithClassification(
                new DefaultCloudRetryClassifier(), 5, Duration.ofMillis(1), Duration.ofMillis(5), 0.0));

        StepVerifier.create(operation)
                .expectErrorMatches(InterruptedException.class::isInstance)
                .verify(Duration.ofSeconds(5));

        Assertions.assertEquals(1, attempts.get(), "an interrupt must never be retried");
    }

    /**
     * H4: proves cancellation actually stops a SCHEDULED backoff from firing, not merely that a
     * non-retryable classification short-circuits before any backoff is scheduled at all.
     */
    @Test
    void cancellingDuringAScheduledBackoffPreventsTheRetryAttemptFromEverRunning() throws InterruptedException {
        final AtomicInteger attempts = new AtomicInteger();
        final CloudRetryClassifier alwaysTransient = throwable -> CloudRetryClassification.RETRYABLE_TRANSIENT;

        final Mono<String> operation = Mono.<String>defer(() -> {
            attempts.incrementAndGet();
            return Mono.error(new RuntimeException("transient"));
        }).retryWhen(CloudRetrySpecs.backoffWithClassification(
                alwaysTransient, 10, Duration.ofMillis(200), Duration.ofMillis(200), 0.0));

        final Disposable subscription = operation.subscribe();
        Thread.sleep(50);
        Assertions.assertEquals(1, attempts.get(),
                "only the first attempt should have run while the retry is still backing off");

        subscription.dispose();

        Thread.sleep(400);
        Assertions.assertEquals(1, attempts.get(),
                "cancellation must prevent the scheduled retry attempt from ever running, not merely race it");
    }

    @Test
    void rejectsNullClassifierAndNullDurations() {
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudRetrySpecs.backoffWithClassification(null, 1, Duration.ofMillis(1), Duration.ofMillis(5), 0.0));
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudRetrySpecs.backoffWithClassification(
                        new DefaultCloudRetryClassifier(), 1, null, Duration.ofMillis(5), 0.0));
    }
}
