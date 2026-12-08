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

import java.time.Duration;
import java.io.Serial;
import java.io.Serializable;
import java.util.Optional;

/**
 * Bounded retry guidance safe to pass from a provider leaf to governance code.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param disposition explicit retry classification
 * @param delayMillis validated delay in milliseconds, or {@code -1} when absent
 * @since 2.0.0
 */
public record RetryDirective(RetryDisposition disposition, long delayMillis)
        implements Serializable
{

    /** Largest provider-supplied delay accepted by the neutral API. */
    public static final Duration MAX_DELAY = Duration.ofDays(7);

    @Serial
    private static final long serialVersionUID = 1L;

    private static final long NO_DELAY = -1L;

    /** Validates the disposition/delay invariant and bounds serialized state. */
    public RetryDirective {
        if (disposition == null) {
            throw new ChatValidationException("retry disposition must not be null");
        }
        if (disposition == RetryDisposition.RETRYABLE_AFTER) {
            if (delayMillis < 0 || delayMillis > MAX_DELAY.toMillis()) {
                throw new ChatValidationException("retry delay must be between zero and " +
                        MAX_DELAY.toSeconds() + " seconds");
            }
        } else if (delayMillis != NO_DELAY) {
            throw new ChatValidationException("retry delay is only valid for RETRYABLE_AFTER");
        }
    }

    /**
     * Returns the validated delay when the disposition carries one.
     *
     * @return optional retry delay
     */
    public Optional<Duration> delay() {
        return delayMillis == NO_DELAY ? Optional.empty() :
                Optional.of(Duration.ofMillis(delayMillis));
    }

    /**
     * Creates a non-retryable directive.
     *
     * @return a non-retryable directive
     */
    public static RetryDirective nonRetryable() {
        return new RetryDirective(RetryDisposition.NON_RETRYABLE, NO_DELAY);
    }

    /**
     * Creates a retryable directive without provider delay guidance.
     *
     * @return a retryable directive without provider delay guidance
     */
    public static RetryDirective retryableDelayUnknown() {
        return new RetryDirective(RetryDisposition.RETRYABLE_DELAY_UNKNOWN, NO_DELAY);
    }

    /**
     * Creates a retryable directive with provider delay guidance.
     *
     * @param delay non-negative delay no greater than {@link #MAX_DELAY}
     * @return validated directive
     */
    public static RetryDirective retryableAfter(final Duration delay) {
        if (delay == null) {
            throw new ChatValidationException("retry delay must not be null");
        }
        if (delay.compareTo(Duration.ZERO) < 0 || delay.compareTo(MAX_DELAY) > 0) {
            throw new ChatValidationException("retry delay exceeds the supported range");
        }
        final long millis;
        try {
            millis = delay.toMillis();
        } catch (ArithmeticException exception) {
            throw new ChatValidationException("retry delay exceeds the supported range");
        }
        return new RetryDirective(RetryDisposition.RETRYABLE_AFTER, millis);
    }
}
