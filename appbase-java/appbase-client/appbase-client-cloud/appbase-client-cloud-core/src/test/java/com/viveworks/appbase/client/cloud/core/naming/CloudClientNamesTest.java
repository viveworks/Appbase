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

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudClientNamesTest {

    @Test
    void labelContainsAllFourComponents() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "tenant-1", "ref-1");
        Assertions.assertEquals("AWS:tenant-1:ref-1:objectstore", CloudClientNames.label(ref, "objectstore"));
    }

    @Test
    void twoDifferentReferencesNeverProduceTheSameLabelForTheSameConcern() {
        // Would collide under naive "a+b+c" concatenation if tenantId/referenceId boundaries
        // were ambiguous; CloudCredentialReference's own reserved-delimiter rejection is what
        // makes this provably impossible here, not luck -- this test is the regression guard.
        final CloudCredentialReference a = new CloudCredentialReference(CloudProvider.AWS, "tenant", "1-ref");
        final CloudCredentialReference b = new CloudCredentialReference(CloudProvider.AWS, "tenant-1", "ref");

        Assertions.assertNotEquals(CloudClientNames.label(a, "x"), CloudClientNames.label(b, "x"));
    }

    @Test
    void rejectsAConcernContainingTheReservedDelimiter() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "tenant", "ref");
        Assertions.assertThrows(IllegalArgumentException.class, () -> CloudClientNames.label(ref, "object:store"));
    }

    @Test
    void rejectsNullReferenceAndBlankConcern() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "tenant", "ref");
        Assertions.assertThrows(RuntimeException.class, () -> CloudClientNames.label(null, "x"));
        Assertions.assertThrows(RuntimeException.class, () -> CloudClientNames.label(ref, " "));
    }

    @Test
    void rejectsAnOverLengthConcern() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "tenant", "ref");
        Assertions.assertThrows(IllegalArgumentException.class, () -> CloudClientNames.label(ref, "c".repeat(129)));
    }

    @Test
    void rejectionMessageNeverEchoesTheRejectedConcern() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "tenant", "ref");
        final String sentinelSecret = "super-secret-token-value-should-never-appear-in-a-message";

        final IllegalArgumentException thrown = Assertions.assertThrows(IllegalArgumentException.class,
                () -> CloudClientNames.label(ref, sentinelSecret + ":with-colon"));

        Assertions.assertFalse(thrown.getMessage().contains(sentinelSecret));
    }
}
