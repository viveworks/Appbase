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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Instant;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MaterializationLeaseTest {

    @Test
    void ac3076_4LeaseCarriesOnlyOpaquePlacementAndExpiryCoordinates() {
        final Instant expiry = Instant.parse("2026-12-24T16:00:00Z");
        final MaterializationLease lease =
                new MaterializationLease("lease-42", CloudProvider.AZURE, "canada-central", expiry);

        Assertions.assertEquals("lease-42", lease.getOpaqueReference());
        Assertions.assertEquals(CloudProvider.AZURE, lease.getProvider());
        Assertions.assertEquals("canada-central", lease.getRegion());
        Assertions.assertEquals(expiry, lease.getExpiresAt());
    }

    @Test
    void ac3076_4LeaseRejectsProviderUrisAndRedactsItsOpaqueReference() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> new MaterializationLease(
                "s3://tenant-bucket/object", CloudProvider.AWS, "ca-central-1", Instant.now()));

        final String diagnostic = new MaterializationLease(
                "sensitive-reference", CloudProvider.AWS, "ca-central-1", Instant.now()).toString();
        Assertions.assertFalse(diagnostic.contains("sensitive-reference"));
        Assertions.assertTrue(diagnostic.contains("<redacted>"));
    }

    @Test
    void renewalGenerationParticipatesInIdentityWithoutExposingCapability() {
        final Instant expiry = Instant.parse("2026-12-25T00:00:00Z");
        final MaterializationLease first =
                new MaterializationLease("lease-42", CloudProvider.AWS, "ca-central-1", expiry, 1L);
        final MaterializationLease renewed =
                new MaterializationLease("lease-43", CloudProvider.AWS, "ca-central-1", expiry, 2L);

        Assertions.assertEquals(1L, first.getGeneration());
        Assertions.assertEquals(2L, renewed.getGeneration());
        Assertions.assertNotEquals(first, renewed);
        Assertions.assertFalse(renewed.toString().contains("lease-43"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new MaterializationLease(
                "lease-44", CloudProvider.AWS, "ca-central-1", expiry, 0L));
    }
}
