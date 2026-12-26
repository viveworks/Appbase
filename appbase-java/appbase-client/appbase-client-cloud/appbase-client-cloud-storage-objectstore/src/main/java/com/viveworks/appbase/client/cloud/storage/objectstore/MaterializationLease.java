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

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.time.Instant;
import java.util.Objects;

/**
 * Opaque, time-bounded authority for a provider leaf to consume a staged object. It intentionally
 * carries no bucket, container, object key, provider URI, credential, or storage client. The
 * object-store leaf that issued the reference resolves it internally and rejects it after
 * {@link #getExpiresAt()}. The reference is a bearer capability and must never be logged. A
 * renewal rotates that capability and advances {@link #getGeneration()}, making the old lease
 * stale immediately.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationLease {

    private final String opaqueReference;
    private final CloudProvider provider;
    private final String region;
    private final Instant expiresAt;
    private final long generation;

    /**
     * Creates the opaque result of an admitted materialization.
     *
     * @param opaqueReference narrow non-URI reference resolvable only inside the provider leaf
     * @param provider consuming provider
     * @param region staging region
     * @param expiresAt absolute expiry enforced by the lease manager
     */
    public MaterializationLease(
            final String opaqueReference,
            final CloudProvider provider,
            final String region,
            final Instant expiresAt)
    {
        this(opaqueReference, provider, region, expiresAt, 1L);
    }

    /**
     * Creates a generation-fenced opaque materialization lease.
     *
     * @param opaqueReference narrow non-URI reference resolvable only inside the provider leaf
     * @param provider consuming provider
     * @param region staging region
     * @param expiresAt absolute expiry enforced by the lease manager
     * @param generation positive fencing generation
     */
    public MaterializationLease(
            final String opaqueReference,
            final CloudProvider provider,
            final String region,
            final Instant expiresAt,
            final long generation)
    {
        this.opaqueReference = SafeIdentifiers.require(opaqueReference, "opaqueReference");
        this.provider = Objects.requireNonNull(provider, "provider must not be null");
        this.region = SafeIdentifiers.require(region, "region");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (generation < 1L) {
            throw new IllegalArgumentException("generation must be positive");
        }
        this.generation = generation;
    }

    /**
     * Returns the opaque, non-URI leaf reference; callers must not log it.
     *
     * @return opaque, non-URI leaf reference
     */
    public String getOpaqueReference() {
        return opaqueReference;
    }

    /**
     * Returns the provider permitted to resolve the opaque reference.
     *
     * @return provider permitted to resolve the opaque reference
     */
    public CloudProvider getProvider() {
        return provider;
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
     * Returns the absolute expiry.
     *
     * @return absolute expiry
     */
    public Instant getExpiresAt() {
        return expiresAt;
    }

    /**
     * Returns the fencing generation. Only the current generation may renew, resolve, or release
     * the staged object.
     *
     * @return positive fencing generation
     */
    public long getGeneration() {
        return generation;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MaterializationLease)) {
            return false;
        }
        final MaterializationLease that = (MaterializationLease) o;
        return opaqueReference.equals(that.opaqueReference) &&
                provider == that.provider &&
                region.equals(that.region) &&
                expiresAt.equals(that.expiresAt) &&
                generation == that.generation;
    }

    @Override
    public int hashCode() {
        return Objects.hash(opaqueReference, provider, region, expiresAt, generation);
    }

    @Override
    public String toString() {
        return "MaterializationLease{" +
                "opaqueReference=<redacted>" +
                ", provider=" + provider +
                ", region='" + region + '\'' +
                ", expiresAt=" + expiresAt +
                ", generation=" + generation +
                '}';
    }
}
