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

package com.viveworks.appbase.client.cloud.core.naming;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.core.util.AppbaseUtil;

/**
 * One deterministic, collision-free label per (reference, concern), for health-check names,
 * metric tags, and tracing operation names alike. Needed because N01 is the first thing in
 * Appbase with a tenant dimension at all: the existing {@code S3HealthChecker} keys its
 * {@link com.viveworks.appbase.service.health.HealthCheck} solely on
 * {@code S3ClientsService.class.getName()} -- one key per JVM, correct when there is exactly
 * one tenant, silently wrong (two tenants' health/metrics merged under one label) the moment
 * there is more than one, which {@link CloudCredentialReference} now makes possible. A leaf's
 * own {@code HealthChecker} (same shape as {@code S3HealthChecker}/{@code ZooKeeperHealthChecker},
 * still registered one layer up in {@code appbase-service-core} -- this module has no
 * dependency on it, matching the existing client/service layering) uses this for its
 * {@link com.viveworks.appbase.service.health.HealthCheck}'s name.
 *
 * <p>Collision-free because {@link CloudCredentialReference} already rejects {@code ':'} in
 * {@code tenantId}/{@code referenceId} at construction, so delimiter-joining here can never
 * produce the same label for two different (reference, concern) pairs.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class CloudClientNames {

    private CloudClientNames() {
    }

    /**
     * Builds one deterministic, collision-free label for the given reference and concern.
     *
     * @param reference the credential reference the labeled client/operation runs under
     * @param concern a short name for the SPI concern (e.g. {@code "objectstore"}, {@code "secrets"})
     * @return {@code provider:tenantId:referenceId:concern}
     * @throws IllegalArgumentException if {@code concern} does not match {@link SafeIdentifiers#SAFE_IDENTIFIER}
     *         (round-3 review follow-up: {@code concern} is held to the same bound as
     *         {@code tenantId}/{@code referenceId} now, not just a blank/{@code ':'} check -- the
     *         rejection message never echoes {@code concern} itself)
     */
    public static String label(final CloudCredentialReference reference, final String concern) {
        AppbaseUtil.notNull(reference, "reference");
        SafeIdentifiers.require(concern, "concern");
        return reference.getProvider() + ":" + reference.getTenantId() + ":" + reference.getReferenceId() + ":" + concern;
    }
}
