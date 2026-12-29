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

package com.viveworks.appbase.client.cloud.aws.s3.objectstore;

import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.time.Duration;

/**
 * Bounded native-S3 multipart policy. Defaults follow S3's portable 5 MiB non-final-part
 * minimum and a three-attempt abort/list-parts verification loop. Deployments may tighten the
 * part size or cleanup budget without changing the multipart state machine.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class S3MultipartConfiguration {

    /** S3's portable minimum for every completed part except the final part. */
    public static final int S3_MIN_NON_FINAL_PART_BYTES =
            ObjectStoreAccessor.MIN_MULTIPART_NON_FINAL_PART_BYTES;

    private static final int DEFAULT_CLEANUP_MAX_ATTEMPTS = 3;
    private static final Duration DEFAULT_CLEANUP_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration DEFAULT_CLEANUP_BACKOFF = Duration.ofMillis(100);

    private final int minimumNonFinalPartBytes;
    private final int cleanupMaxAttempts;
    private final Duration cleanupTimeout;
    private final Duration cleanupBackoff;

    /** Creates the owner-approved default policy. */
    public S3MultipartConfiguration() {
        this(
                S3_MIN_NON_FINAL_PART_BYTES,
                DEFAULT_CLEANUP_MAX_ATTEMPTS,
                DEFAULT_CLEANUP_TIMEOUT,
                DEFAULT_CLEANUP_BACKOFF);
    }

    /**
     * Creates a bounded policy with explicit deployment-controlled limits.
     *
     * @param minimumNonFinalPartBytes minimum bytes in every non-final completed part
     * @param cleanupMaxAttempts maximum joined abort/list-parts attempts
     * @param cleanupTimeout hard deadline for one complete cleanup sequence
     * @param cleanupBackoff delay between cleanup verification attempts
     */
    public S3MultipartConfiguration(
            final int minimumNonFinalPartBytes,
            final int cleanupMaxAttempts,
            final Duration cleanupTimeout,
            final Duration cleanupBackoff)
    {
        if (minimumNonFinalPartBytes < S3_MIN_NON_FINAL_PART_BYTES ||
                minimumNonFinalPartBytes > ObjectStoreAccessor.MAX_MULTIPART_PART_BYTES)
        {
            throw new IllegalArgumentException("minimumNonFinalPartBytes is outside portable S3 bounds");
        }
        if (cleanupMaxAttempts < 1) {
            throw new IllegalArgumentException("cleanupMaxAttempts must be positive");
        }
        this.cleanupTimeout = requirePositive(cleanupTimeout, "cleanupTimeout");
        this.cleanupBackoff = requireNonNegative(cleanupBackoff, "cleanupBackoff");
        this.minimumNonFinalPartBytes = minimumNonFinalPartBytes;
        this.cleanupMaxAttempts = cleanupMaxAttempts;
    }

    /**
     * Returns the configured minimum bytes in every non-final completed part.
     *
     * @return configured minimum bytes in every non-final completed part
     */
    public int getMinimumNonFinalPartBytes() {
        return minimumNonFinalPartBytes;
    }

    /**
     * Returns the maximum abort/list-parts verification attempts.
     *
     * @return maximum abort/list-parts verification attempts
     */
    public int getCleanupMaxAttempts() {
        return cleanupMaxAttempts;
    }

    /**
     * Returns the hard deadline for one complete cleanup sequence.
     *
     * @return hard deadline for one complete cleanup sequence
     */
    public Duration getCleanupTimeout() {
        return cleanupTimeout;
    }

    /**
     * Returns the delay between cleanup verification attempts.
     *
     * @return delay between cleanup verification attempts
     */
    public Duration getCleanupBackoff() {
        return cleanupBackoff;
    }

    private static Duration requirePositive(final Duration value, final String name) {
        final Duration checked = AppbaseUtil.notNull(value, name);
        if (checked.isZero() || checked.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return checked;
    }

    private static Duration requireNonNegative(final Duration value, final String name) {
        final Duration checked = AppbaseUtil.notNull(value, name);
        if (checked.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return checked;
    }
}
