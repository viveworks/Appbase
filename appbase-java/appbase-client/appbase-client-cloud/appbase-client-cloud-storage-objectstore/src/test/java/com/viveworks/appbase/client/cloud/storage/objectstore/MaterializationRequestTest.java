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

import java.time.Duration;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MaterializationRequestTest {

    @Test
    void ac3076_4CrossRegionPlacementRequiresExplicitPolicyApproval() {
        final MaterializationRequest unapproved = request(
                "ca-central-1", "us-east-1", Duration.ofMinutes(5), false);
        Assertions.assertFalse(unapproved.isCrossRegionAllowed());

        final MaterializationRequest approved = request(
                "ca-central-1", "us-east-1", Duration.ofMinutes(5), true);
        Assertions.assertTrue(approved.isCrossRegionAllowed());
    }

    @Test
    void ac3076_4TtlIsBoundedAndSensitiveCoordinatesAreRedacted() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> request("ca-central-1", "ca-central-1", Duration.ZERO, false));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> request("ca-central-1", "ca-central-1", Duration.ofHours(25), false));

        final String diagnostic = request(
                "ca-central-1", "ca-central-1", Duration.ofMinutes(5), false).toString();
        Assertions.assertFalse(diagnostic.contains("private/object.png"));
        Assertions.assertFalse(diagnostic.contains("source-v1"));
        Assertions.assertFalse(diagnostic.contains("consent-42"));
    }

    private static MaterializationRequest request(
            final String sourceRegion,
            final String targetRegion,
            final Duration ttl,
            final boolean crossRegionAllowed)
    {
        return new MaterializationRequest(
                "tenant-42",
                "private/object.png",
                "source-v1",
                CloudProvider.AWS,
                sourceRegion,
                targetRegion,
                "vision-moderation",
                "consent-42",
                ttl,
                crossRegionAllowed);
    }
}
