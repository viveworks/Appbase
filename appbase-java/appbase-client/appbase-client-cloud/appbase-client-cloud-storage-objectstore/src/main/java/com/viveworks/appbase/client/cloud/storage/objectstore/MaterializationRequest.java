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

import java.time.Duration;
import java.util.Objects;

/**
 * Policy-bearing request to stage one object for a provider leaf without exposing a provider URI
 * or giving the caller a second storage client. The acquiring implementation authorizes
 * {@code tenantId}, encrypts the transfer and staged object, and audits the purpose/consent
 * coordinates before returning a {@link MaterializationLease}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationRequest {

    /** Portable upper bound; shorter provider- or tenant-policy limits may still apply. */
    public static final Duration MAX_TTL = Duration.ofHours(24);

    private final String tenantId;
    private final String sourceKey;
    private final String sourceVersion;
    private final CloudProvider targetProvider;
    private final String sourceRegion;
    private final String targetRegion;
    private final String purpose;
    private final String consentReference;
    private final Duration ttl;
    private final boolean crossRegionAllowed;

    /**
     * Creates a policy-bearing materialization request.
     *
     * @param tenantId tenant being authorized
     * @param sourceKey tenant-owned object key
     * @param sourceVersion immutable source version selected for this request
     * @param targetProvider provider that will consume the staged object
     * @param sourceRegion current object region
     * @param targetRegion permitted staging region
     * @param purpose audited processing purpose
     * @param consentReference opaque consent record reference
     * @param ttl maximum lifetime of staged content
     * @param crossRegionAllowed whether policy explicitly permits different source/target regions
     */
    public MaterializationRequest(
            final String tenantId,
            final String sourceKey,
            final String sourceVersion,
            final CloudProvider targetProvider,
            final String sourceRegion,
            final String targetRegion,
            final String purpose,
            final String consentReference,
            final Duration ttl,
            final boolean crossRegionAllowed)
    {
        this.tenantId = SafeIdentifiers.require(tenantId, "tenantId");
        this.sourceKey = ObjectKeys.requireValid(sourceKey);
        this.sourceVersion = SafeIdentifiers.require(sourceVersion, "sourceVersion");
        this.targetProvider = Objects.requireNonNull(targetProvider, "targetProvider must not be null");
        this.sourceRegion = SafeIdentifiers.require(sourceRegion, "sourceRegion");
        this.targetRegion = SafeIdentifiers.require(targetRegion, "targetRegion");
        this.purpose = SafeIdentifiers.require(purpose, "purpose");
        this.consentReference = SafeIdentifiers.require(consentReference, "consentReference");
        this.ttl = requireTtl(ttl);
        this.crossRegionAllowed = crossRegionAllowed;
    }

    /**
     * Returns the tenant being authorized.
     *
     * @return tenant being authorized
     */
    public String getTenantId() {
        return tenantId;
    }

    /**
     * Returns the tenant-owned source object key; callers must not log it.
     *
     * @return tenant-owned source object key
     */
    public String getSourceKey() {
        return sourceKey;
    }

    /**
     * Returns the immutable source version selected for this request; callers must not log it.
     *
     * @return immutable source version
     */
    public String getSourceVersion() {
        return sourceVersion;
    }

    /**
     * Returns the provider selected by placement policy.
     *
     * @return provider selected by placement policy
     */
    public CloudProvider getTargetProvider() {
        return targetProvider;
    }

    /**
     * Returns the current object region.
     *
     * @return current object region
     */
    public String getSourceRegion() {
        return sourceRegion;
    }

    /**
     * Returns the permitted staging region.
     *
     * @return permitted staging region
     */
    public String getTargetRegion() {
        return targetRegion;
    }

    /**
     * Returns the audited processing purpose.
     *
     * @return audited processing purpose
     */
    public String getPurpose() {
        return purpose;
    }

    /**
     * Returns the opaque consent-record reference; callers must not log it.
     *
     * @return opaque consent-record reference
     */
    public String getConsentReference() {
        return consentReference;
    }

    /**
     * Returns the maximum staged-content lifetime.
     *
     * @return maximum staged-content lifetime
     */
    public Duration getTtl() {
        return ttl;
    }

    /**
     * Returns whether policy explicitly approved different source and target regions.
     *
     * @return whether policy explicitly approved different source and target regions
     */
    public boolean isCrossRegionAllowed() {
        return crossRegionAllowed;
    }

    @Override
    public String toString() {
        return "MaterializationRequest{" +
                "tenantId='" + tenantId + '\'' +
                ", sourceKey=<redacted>" +
                ", sourceVersion=<redacted>" +
                ", targetProvider=" + targetProvider +
                ", sourceRegion='" + sourceRegion + '\'' +
                ", targetRegion='" + targetRegion + '\'' +
                ", purpose='" + purpose + '\'' +
                ", consentReference=<redacted>" +
                ", ttl=" + ttl +
                ", crossRegionAllowed=" + crossRegionAllowed +
                '}';
    }

    private static Duration requireTtl(final Duration value) {
        if (value == null || value.isZero() || value.isNegative() || value.compareTo(MAX_TTL) > 0) {
            throw new IllegalArgumentException("ttl must be positive and no greater than " + MAX_TTL);
        }
        return value;
    }
}
