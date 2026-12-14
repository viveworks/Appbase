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

package com.viveworks.appbase.client.cloud.core.identity;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.Map;

/**
 * Resolves which {@link CloudCredentialReference} applies by walking
 * {@link CloudIdentityPrecedence} in its declared, highest-first order -- the one mechanical
 * implementation of "provider identity/configuration precedence" every leaf shares, so the
 * order is enforced here once rather than re-implemented (and risking drift) per concern.
 *
 * <p>Bound to an expected (provider, tenantId): a candidate at ANY precedence level that does
 * not match both fails the whole resolution closed ({@link CloudIdentityResolutionException})
 * rather than being silently skipped in favor of the next level. Skipping would mean a
 * misconfigured entry for the wrong tenant or provider could sit at a high-precedence level
 * forever without ever being used OR ever being caught -- failing closed makes a bad candidate
 * map visible immediately instead of invisible until the one day every other level is also
 * empty.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class CloudCredentialReferenceResolver {

    private CloudCredentialReferenceResolver() {
    }

    /**
     * Returns the candidate at the highest-precedence {@link CloudIdentityPrecedence} level
     * present in {@code candidatesByPrecedence}, highest-first per {@link CloudIdentityPrecedence}'s
     * declared enum order (its {@link Enum#ordinal()}) -- but only once it is confirmed to match
     * {@code expectedProvider}/{@code expectedTenantId}.
     *
     * @param candidatesByPrecedence a (possibly sparse/empty) map from precedence level to the
     *                               reference configured at that level; a missing or {@code
     *                               null}-valued key means "nothing configured at that level"
     * @param expectedProvider the provider the caller is actually resolving for
     * @param expectedTenantId the tenant the caller is actually resolving for
     * @return the highest-precedence configured reference that matches both
     * @throws CloudIdentityResolutionException if no level has a configured reference, or if the
     *                               highest-precedence configured one does not match -- fails
     *                               closed rather than guessing a default or skipping ahead
     */
    public static CloudCredentialReference resolve(
            final Map<CloudIdentityPrecedence, CloudCredentialReference> candidatesByPrecedence,
            final CloudProvider expectedProvider,
            final String expectedTenantId)
    {
        AppbaseUtil.notNull(candidatesByPrecedence, "candidatesByPrecedence");
        AppbaseUtil.notNull(expectedProvider, "expectedProvider");
        AppbaseUtil.notBlank(expectedTenantId, "expectedTenantId");
        for (final CloudIdentityPrecedence level : CloudIdentityPrecedence.values()) {
            final CloudCredentialReference candidate = candidatesByPrecedence.get(level);
            if (candidate == null) {
                continue;
            }
            if (candidate.getProvider() != expectedProvider || !candidate.getTenantId().equals(expectedTenantId)) {
                throw CloudIdentityResolutionException.candidateMismatch(level, expectedProvider, expectedTenantId);
            }
            return candidate;
        }
        throw CloudIdentityResolutionException.noCandidateConfigured(expectedProvider, expectedTenantId);
    }
}
