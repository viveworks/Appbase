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

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.time.Duration;

/**
 * Deployment-owned coordinates and limits for the AWS S3 materialization lease leaf. Buckets,
 * prefixes, and KMS keys are configuration rather than protocol constants so environments can
 * select real alternatives without changing lease semantics.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class S3MaterializationConfiguration {

    /** Owner-approved maximum absolute lease term from original acquisition. */
    public static final Duration DEFAULT_MAXIMUM_ABSOLUTE_TERM = Duration.ofHours(24);
    /** Owner-approved retained tombstone duration. */
    public static final Duration DEFAULT_TOMBSTONE_RETENTION = Duration.ofDays(30);

    private final String sourceBucket;
    private final String stagingBucket;
    private final String stagingPrefix;
    private final String region;
    private final String kmsKeyId;
    private final Duration maximumAbsoluteTerm;
    private final Duration tombstoneRetention;

    /**
     * Creates the owner-approved default term and tombstone policy.
     *
     * @param sourceBucket tenant-scoped source bucket
     * @param stagingBucket dedicated versioned staging bucket
     * @param stagingPrefix deployment-owned key prefix
     * @param region staging region
     * @param kmsKeyId configured per-environment KMS CMK identifier
     */
    public S3MaterializationConfiguration(
            final String sourceBucket,
            final String stagingBucket,
            final String stagingPrefix,
            final String region,
            final String kmsKeyId)
    {
        this(
                sourceBucket,
                stagingBucket,
                stagingPrefix,
                region,
                kmsKeyId,
                DEFAULT_MAXIMUM_ABSOLUTE_TERM,
                DEFAULT_TOMBSTONE_RETENTION);
    }

    /**
     * Creates an explicitly configured S3 materialization policy.
     *
     * @param sourceBucket tenant-scoped source bucket
     * @param stagingBucket dedicated versioned staging bucket
     * @param stagingPrefix deployment-owned key prefix
     * @param region staging region
     * @param kmsKeyId configured per-environment KMS CMK identifier
     * @param maximumAbsoluteTerm absolute renewal ceiling from acquisition
     * @param tombstoneRetention retained cleanup proof duration
     */
    public S3MaterializationConfiguration(
            final String sourceBucket,
            final String stagingBucket,
            final String stagingPrefix,
            final String region,
            final String kmsKeyId,
            final Duration maximumAbsoluteTerm,
            final Duration tombstoneRetention)
    {
        this.sourceBucket = requireText(sourceBucket, "sourceBucket");
        this.stagingBucket = requireText(stagingBucket, "stagingBucket");
        this.stagingPrefix = requirePrefix(stagingPrefix);
        this.region = SafeIdentifiers.require(region, "region");
        this.kmsKeyId = requireText(kmsKeyId, "kmsKeyId");
        this.maximumAbsoluteTerm = requirePositive(
                maximumAbsoluteTerm, "maximumAbsoluteTerm");
        if (maximumAbsoluteTerm.compareTo(DEFAULT_MAXIMUM_ABSOLUTE_TERM) > 0) {
            throw new IllegalArgumentException(
                    "maximumAbsoluteTerm must not exceed " + DEFAULT_MAXIMUM_ABSOLUTE_TERM);
        }
        this.tombstoneRetention = requirePositive(tombstoneRetention, "tombstoneRetention");
    }

    /**
     * Returns the tenant-scoped source bucket.
     *
     * @return tenant-scoped source bucket
     */
    public String getSourceBucket() {
        return sourceBucket;
    }

    /**
     * Returns the dedicated versioned staging bucket.
     *
     * @return dedicated versioned staging bucket
     */
    public String getStagingBucket() {
        return stagingBucket;
    }

    /**
     * Returns the normalized deployment-owned key prefix.
     *
     * @return normalized deployment-owned key prefix ending in {@code /}
     */
    public String getStagingPrefix() {
        return stagingPrefix;
    }

    /**
     * Returns the staging region.
     *
     * @return staging region
     */
    public String getRegion() {
        return region;
    }

    /**
     * Returns the configured per-environment KMS CMK identifier.
     *
     * @return configured per-environment KMS CMK identifier
     */
    public String getKmsKeyId() {
        return kmsKeyId;
    }

    /**
     * Returns the absolute renewal ceiling from acquisition.
     *
     * @return absolute renewal ceiling from acquisition
     */
    public Duration getMaximumAbsoluteTerm() {
        return maximumAbsoluteTerm;
    }

    /**
     * Returns the retained cleanup proof duration.
     *
     * @return retained cleanup proof duration
     */
    public Duration getTombstoneRetention() {
        return tombstoneRetention;
    }

    private static String requirePrefix(final String value) {
        final String prefix = requireText(value, "stagingPrefix");
        return prefix.endsWith("/") ? prefix : prefix + "/";
    }

    private static String requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static Duration requirePositive(final Duration value, final String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
