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

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable tenant-to-policy configuration. Exact tenant selection avoids fallback between
 * tenants; a missing entry deterministically selects the deny-all policy.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ConfiguredMaterializationPolicy implements MaterializationPolicy {

    private static final String DENY_POLICY_REFERENCE = "deny-default";
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final int HIGH_NIBBLE_SHIFT = 4;
    private static final int NIBBLE_MASK = 0x0f;
    private static final int MOST_SIGNIFICANT_LENGTH_BYTE_SHIFT = 24;
    private static final int SECOND_LENGTH_BYTE_SHIFT = 16;
    private static final int THIRD_LENGTH_BYTE_SHIFT = 8;

    private final Map<String, MaterializationPolicyConfiguration> tenantPolicies;

    /**
     * Creates a configuration snapshot keyed by exact tenant identifier.
     *
     * @param tenantPolicies exact tenant-to-policy map; missing tenants deny
     */
    public ConfiguredMaterializationPolicy(
            final Map<String, MaterializationPolicyConfiguration> tenantPolicies)
    {
        Objects.requireNonNull(tenantPolicies, "tenantPolicies must not be null");
        tenantPolicies.forEach((tenant, policy) -> {
            SafeIdentifiers.require(tenant, "tenantId");
            Objects.requireNonNull(policy, "tenant policy must not be null");
        });
        this.tenantPolicies = Map.copyOf(tenantPolicies);
    }

    @Override
    public MaterializationPolicyDecision decide(final MaterializationRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final String correlationReference = fingerprint(request);
        final MaterializationPolicyConfiguration policy = tenantPolicies.get(request.getTenantId());
        if (policy == null) {
            return denied(request, MaterializationPolicyDecision.Denial.TENANT,
                    DENY_POLICY_REFERENCE, correlationReference);
        }
        if (!policy.getAllowedProviders().contains(request.getTargetProvider())) {
            return denied(request, MaterializationPolicyDecision.Denial.PROVIDER,
                    policy.getPolicyReference(), correlationReference);
        }
        if (!policy.getAllowedRegions().contains(request.getTargetRegion())) {
            return denied(request, MaterializationPolicyDecision.Denial.REGION,
                    policy.getPolicyReference(), correlationReference);
        }
        if (!policy.getAllowedPurposes().contains(request.getPurpose())) {
            return denied(request, MaterializationPolicyDecision.Denial.PURPOSE,
                    policy.getPolicyReference(), correlationReference);
        }
        if (request.getTtl().compareTo(policy.getMaximumTerm()) > 0) {
            return denied(request, MaterializationPolicyDecision.Denial.TERM,
                    policy.getPolicyReference(), correlationReference);
        }
        if (!request.getSourceRegion().equals(request.getTargetRegion()) &&
                (!request.isCrossRegionAllowed() || !policy.isCrossRegionAllowed()))
        {
            return denied(request, MaterializationPolicyDecision.Denial.CROSS_REGION,
                    policy.getPolicyReference(), correlationReference);
        }
        return new MaterializationPolicyDecision(
                true,
                MaterializationPolicyDecision.Denial.NONE,
                request.getTtl(),
                policy.getPolicyReference(),
                correlationReference);
    }

    private static MaterializationPolicyDecision denied(
            final MaterializationRequest request,
            final MaterializationPolicyDecision.Denial denial,
            final String policyReference,
            final String correlationReference)
    {
        return new MaterializationPolicyDecision(
                false, denial, request.getTtl(), policyReference, correlationReference);
    }

    private static String fingerprint(final MaterializationRequest request) {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
        add(digest, request.getTenantId());
        add(digest, request.getSourceKey());
        add(digest, request.getSourceVersion());
        add(digest, request.getTargetProvider().name());
        add(digest, request.getSourceRegion());
        add(digest, request.getTargetRegion());
        add(digest, request.getPurpose());
        final byte[] bytes = digest.digest();
        final StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte current : bytes) {
            value.append(HEX[(current >>> HIGH_NIBBLE_SHIFT) & NIBBLE_MASK]);
            value.append(HEX[current & NIBBLE_MASK]);
        }
        return value.toString();
    }

    private static void add(final MessageDigest digest, final String value) {
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> MOST_SIGNIFICANT_LENGTH_BYTE_SHIFT));
        digest.update((byte) (bytes.length >>> SECOND_LENGTH_BYTE_SHIFT));
        digest.update((byte) (bytes.length >>> THIRD_LENGTH_BYTE_SHIFT));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }
}
