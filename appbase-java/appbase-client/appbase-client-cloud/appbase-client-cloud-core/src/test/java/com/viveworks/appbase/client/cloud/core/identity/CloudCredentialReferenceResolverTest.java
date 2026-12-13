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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudCredentialReferenceResolverTest {

    private static final CloudProvider EXPECTED_PROVIDER = CloudProvider.AWS;
    private static final String EXPECTED_TENANT_ID = "tenant-1";

    private static CloudCredentialReference refFor(final String referenceId) {
        return new CloudCredentialReference(EXPECTED_PROVIDER, EXPECTED_TENANT_ID, referenceId);
    }

    private static CloudCredentialReference refFor(final CloudProvider provider, final String tenantId, final String referenceId) {
        return new CloudCredentialReference(provider, tenantId, referenceId);
    }

    @Test
    void explicitOverrideWinsOverEveryOtherLevel() {
        final Map<CloudIdentityPrecedence, CloudCredentialReference> candidates = new EnumMap<>(CloudIdentityPrecedence.class);
        candidates.put(CloudIdentityPrecedence.EXPLICIT_OVERRIDE, refFor("explicit"));
        candidates.put(CloudIdentityPrecedence.CONCERN_CONFIGURATION, refFor("concern"));
        candidates.put(CloudIdentityPrecedence.TENANT_DEFAULT, refFor("tenant-default"));
        candidates.put(CloudIdentityPrecedence.PROVIDER_DEFAULT, refFor("provider-default"));

        Assertions.assertEquals(refFor("explicit"),
                CloudCredentialReferenceResolver.resolve(candidates, EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
    }

    @Test
    void fallsThroughToTheHighestPresentLevelWhenHigherLevelsAreAbsent() {
        final Map<CloudIdentityPrecedence, CloudCredentialReference> candidates = new EnumMap<>(CloudIdentityPrecedence.class);
        candidates.put(CloudIdentityPrecedence.TENANT_DEFAULT, refFor("tenant-default"));
        candidates.put(CloudIdentityPrecedence.PROVIDER_DEFAULT, refFor("provider-default"));

        Assertions.assertEquals(refFor("tenant-default"),
                CloudCredentialReferenceResolver.resolve(candidates, EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
    }

    @Test
    void failsClosedWhenNoLevelHasAConfiguredReference() {
        Assertions.assertThrows(CloudIdentityResolutionException.class,
                () -> CloudCredentialReferenceResolver.resolve(
                        new EnumMap<>(CloudIdentityPrecedence.class), EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
    }

    @Test
    void rejectsNullMapAndNullOrBlankExpectedValues() {
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudCredentialReferenceResolver.resolve(null, EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudCredentialReferenceResolver.resolve(new EnumMap<>(CloudIdentityPrecedence.class), null, EXPECTED_TENANT_ID));
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudCredentialReferenceResolver.resolve(new EnumMap<>(CloudIdentityPrecedence.class), EXPECTED_PROVIDER, ""));
    }

    /** H5: a wrong-tenant entry at the highest configured level must fail closed, never silently win. */
    @Test
    void failsClosedOnACrossTenantSubstitutionAtTheHighestConfiguredLevel() {
        final Map<CloudIdentityPrecedence, CloudCredentialReference> candidates = new EnumMap<>(CloudIdentityPrecedence.class);
        candidates.put(CloudIdentityPrecedence.EXPLICIT_OVERRIDE, refFor(EXPECTED_PROVIDER, "some-other-tenant", "explicit"));

        Assertions.assertThrows(CloudIdentityResolutionException.class,
                () -> CloudCredentialReferenceResolver.resolve(candidates, EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
    }

    /** H5: a wrong-provider entry must fail closed too, not just a wrong tenant. */
    @Test
    void failsClosedOnACrossProviderSubstitutionAtTheHighestConfiguredLevel() {
        final Map<CloudIdentityPrecedence, CloudCredentialReference> candidates = new EnumMap<>(CloudIdentityPrecedence.class);
        candidates.put(CloudIdentityPrecedence.EXPLICIT_OVERRIDE, refFor(CloudProvider.GCP, EXPECTED_TENANT_ID, "explicit"));

        Assertions.assertThrows(CloudIdentityResolutionException.class,
                () -> CloudCredentialReferenceResolver.resolve(candidates, EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
    }

    /**
     * H5: a mismatched entry at a HIGH precedence level must not be silently skipped in favor
     * of a matching one at a LOWER level -- it fails the whole resolution closed instead, so a
     * misconfigured high-precedence entry is caught immediately rather than hidden by a
     * correctly-configured fallback.
     */
    @Test
    void doesNotSkipPastAMismatchedHigherLevelToAMatchingLowerLevel() {
        final Map<CloudIdentityPrecedence, CloudCredentialReference> candidates = new EnumMap<>(CloudIdentityPrecedence.class);
        candidates.put(CloudIdentityPrecedence.EXPLICIT_OVERRIDE, refFor(EXPECTED_PROVIDER, "some-other-tenant", "explicit"));
        candidates.put(CloudIdentityPrecedence.TENANT_DEFAULT, refFor("tenant-default"));

        Assertions.assertThrows(CloudIdentityResolutionException.class,
                () -> CloudCredentialReferenceResolver.resolve(candidates, EXPECTED_PROVIDER, EXPECTED_TENANT_ID));
    }
}
