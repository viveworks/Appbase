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

package com.viveworks.appbase.client.cloud.storage.objectstore;

import com.viveworks.appbase.client.cloud.core.error.CloudClientException;

/**
 * Sanitized failure emitted by a {@link MaterializationLeaseManager}. Messages deliberately omit
 * tenant IDs, source keys, consent references, bearer capabilities, provider coordinates, and raw
 * provider messages.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationLeaseException extends CloudClientException {

    private static final long serialVersionUID = 1L;

    /** Stable failure classes suitable for bounded telemetry dimensions. */
    public enum Kind {
        /** Another live owner holds an incompatible lease. */
        CONFLICT,
        /** Tenant, purpose, consent, or placement policy denied the request. */
        UNAUTHORIZED,
        /** The bearer capability is expired, forged, or no longer current. */
        EXPIRED_OR_STALE,
        /** Cleanup continues, but absence has not yet been proved. */
        CLEANUP_PENDING,
        /** A timed-out mutation could not yet be reconciled. */
        OUTCOME_UNKNOWN
    }

    private final Kind kind;

    private MaterializationLeaseException(final Kind kind, final String message) {
        super(message);
        this.kind = kind;
    }

    private MaterializationLeaseException(
            final Kind kind,
            final String message,
            final Throwable cause)
    {
        super(message, cause);
        this.kind = kind;
    }

    /**
     * Returns the stable sanitized failure classification.
     *
     * @return failure classification
     */
    public Kind getKind() {
        return kind;
    }

    /**
     * Creates a sanitized live-owner conflict.
     *
     * @return a sanitized live-owner conflict
     */
    public static MaterializationLeaseException conflict() {
        return new MaterializationLeaseException(Kind.CONFLICT, "Materialization lease conflict");
    }

    /**
     * Creates a sanitized policy denial.
     *
     * @return a sanitized policy denial
     */
    public static MaterializationLeaseException unauthorized() {
        return new MaterializationLeaseException(Kind.UNAUTHORIZED, "Materialization is not authorized");
    }

    /**
     * Creates a sanitized expired, forged, or stale-handle failure.
     *
     * @return a sanitized expired, forged, or stale-handle failure
     */
    public static MaterializationLeaseException expiredOrStale() {
        return new MaterializationLeaseException(
                Kind.EXPIRED_OR_STALE, "Materialization lease is expired or stale");
    }

    /**
     * Creates a sanitized failure when cleanup absence has not yet been proved.
     *
     * @param cause originating cleanup failure
     * @return a sanitized cleanup-pending failure
     */
    public static MaterializationLeaseException cleanupPending(final Throwable cause) {
        return new MaterializationLeaseException(
                Kind.CLEANUP_PENDING, "Materialization cleanup remains pending", cause);
    }

    /**
     * Creates a sanitized failure for an ambiguous mutation result under reconciliation.
     *
     * @param cause originating ambiguous mutation failure
     * @return a sanitized outcome-unknown failure
     */
    public static MaterializationLeaseException outcomeUnknown(final Throwable cause) {
        return new MaterializationLeaseException(
                Kind.OUTCOME_UNKNOWN, "Materialization outcome is not yet known", cause);
    }
}
