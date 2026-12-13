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

import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.util.retry.Retry;
import reactor.util.retry.RetryBackoffSpec;

import java.time.Duration;

/**
 * Builds a classification-aware {@link Retry} spec, the one shared implementation every leaf
 * uses instead of writing its own backoff loop ("leaf-owned retry stacks" the N01 AC
 * prohibits). Same backoff shape as {@code AbstractReactiveAccessor}'s own private
 * {@code retrySpec()} (max attempts / min backoff / max backoff / jitter /
 * {@code onRetryExhaustedThrow}), plus a {@link RetryBackoffSpec#filter} gate so only a
 * {@link CloudRetryClassifier}-approved failure is retried at all.
 *
 * <p>A leaf applies this INSIDE the {@code Supplier<Mono<T>>}/{@code Supplier<Flux<T>>} it
 * hands to {@code AbstractReactiveAccessor.mono(op, supplier)}/{@code flux(op, supplier)}, with
 * that accessor's own {@code ReactiveOperationConfiguration.isRetryEnabled()} set to
 * {@code false} -- so the inherited spine still supplies the per-attempt timeout, metrics,
 * tracing and backpressure (deadlines/cancellation stay exactly as every other reactive client
 * module already gets them), while retry itself runs once, here, with classification, instead
 * of twice or not at all.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class CloudRetrySpecs {

    private CloudRetrySpecs() {
    }

    /**
     * Builds the one shared backoff spec every leaf applies instead of its own retry loop.
     *
     * @param classifier decides which failures are retried at all
     * @param maxAttempts maximum retry attempts (not counting the first try)
     * @param minBackoff backoff before the first retry
     * @param maxBackoff backoff ceiling
     * @param jitterFactor jitter fraction applied to each backoff, in {@code [0, 1]}
     * @return a {@link Retry} spec ready for {@code Mono}/{@code Flux#retryWhen}
     */
    public static Retry backoffWithClassification(
            final CloudRetryClassifier classifier,
            final long maxAttempts,
            final Duration minBackoff,
            final Duration maxBackoff,
            final double jitterFactor)
    {
        AppbaseUtil.notNull(classifier, "classifier");
        AppbaseUtil.notNull(minBackoff, "minBackoff");
        AppbaseUtil.notNull(maxBackoff, "maxBackoff");
        return Retry.backoff(maxAttempts, minBackoff)
                .maxBackoff(maxBackoff)
                .jitter(jitterFactor)
                .filter(throwable -> isRetryable(classifier.classify(throwable)))
                .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure());
    }

    private static boolean isRetryable(final CloudRetryClassification classification) {
        return classification == CloudRetryClassification.RETRYABLE_TRANSIENT ||
                classification == CloudRetryClassification.RETRYABLE_THROTTLED;
    }
}
