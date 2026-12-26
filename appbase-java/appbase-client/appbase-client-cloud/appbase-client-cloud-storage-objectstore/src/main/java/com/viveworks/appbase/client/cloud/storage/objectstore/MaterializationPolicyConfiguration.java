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
import java.util.Set;

/**
 * Named deployment configuration selected for one tenant. Empty allowlists deny every value;
 * cross-region placement is disabled unless both this configuration and the request approve it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationPolicyConfiguration {

    private final String policyReference;
    private final Set<CloudProvider> allowedProviders;
    private final Set<String> allowedRegions;
    private final Set<String> allowedPurposes;
    private final Duration maximumTerm;
    private final boolean crossRegionAllowed;

    /**
     * Creates one named, fail-closed tenant policy.
     *
     * @param policyReference non-secret configuration revision/name
     * @param allowedProviders permitted target providers
     * @param allowedRegions permitted target regions
     * @param allowedPurposes permitted processing purposes
     * @param maximumTerm greatest permitted requested term
     * @param crossRegionAllowed whether this policy permits explicitly approved cross-region work
     */
    public MaterializationPolicyConfiguration(
            final String policyReference,
            final Set<CloudProvider> allowedProviders,
            final Set<String> allowedRegions,
            final Set<String> allowedPurposes,
            final Duration maximumTerm,
            final boolean crossRegionAllowed)
    {
        this.policyReference = SafeIdentifiers.require(policyReference, "policyReference");
        this.allowedProviders = Set.copyOf(Objects.requireNonNull(
                allowedProviders, "allowedProviders must not be null"));
        this.allowedRegions = safeIdentifiers(allowedRegions, "allowedRegions");
        this.allowedPurposes = safeIdentifiers(allowedPurposes, "allowedPurposes");
        if (maximumTerm == null || maximumTerm.isZero() || maximumTerm.isNegative() ||
                maximumTerm.compareTo(MaterializationRequest.MAX_TTL) > 0)
        {
            throw new IllegalArgumentException("maximumTerm must be positive and no greater than request maximum");
        }
        this.maximumTerm = maximumTerm;
        this.crossRegionAllowed = crossRegionAllowed;
    }

    /**
     * Returns the non-secret configuration revision/name.
     *
     * @return non-secret configuration revision/name
     */
    public String getPolicyReference() {
        return policyReference;
    }

    /**
     * Returns the immutable permitted target providers.
     *
     * @return immutable permitted target providers
     */
    public Set<CloudProvider> getAllowedProviders() {
        return allowedProviders;
    }

    /**
     * Returns the immutable permitted target regions.
     *
     * @return immutable permitted target regions
     */
    public Set<String> getAllowedRegions() {
        return allowedRegions;
    }

    /**
     * Returns the immutable permitted purposes.
     *
     * @return immutable permitted purposes
     */
    public Set<String> getAllowedPurposes() {
        return allowedPurposes;
    }

    /**
     * Returns the greatest permitted requested term.
     *
     * @return greatest permitted requested term
     */
    public Duration getMaximumTerm() {
        return maximumTerm;
    }

    /**
     * Returns whether this policy permits explicitly approved cross-region work.
     *
     * @return whether this policy permits explicitly approved cross-region work
     */
    public boolean isCrossRegionAllowed() {
        return crossRegionAllowed;
    }

    private static Set<String> safeIdentifiers(final Set<String> values, final String name) {
        Objects.requireNonNull(values, name + " must not be null");
        values.forEach(value -> SafeIdentifiers.require(value, name));
        return Set.copyOf(values);
    }
}
