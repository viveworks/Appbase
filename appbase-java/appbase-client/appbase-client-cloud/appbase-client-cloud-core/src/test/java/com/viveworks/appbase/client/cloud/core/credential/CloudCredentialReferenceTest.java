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

package com.viveworks.appbase.client.cloud.core.credential;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudCredentialReferenceTest {

    @Test
    void rejectsNullProvider() {
        Assertions.assertThrows(RuntimeException.class,
                () -> new CloudCredentialReference(null, "tenant", "ref"));
    }

    @Test
    void rejectsBlankTenantId() {
        Assertions.assertThrows(RuntimeException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "  ", "ref"));
    }

    @Test
    void rejectsBlankReferenceId() {
        Assertions.assertThrows(RuntimeException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "tenant", ""));
    }

    @Test
    void rejectsColonInTenantId() {
        final IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "tenant:evil", "ref"));
        Assertions.assertTrue(e.getMessage().contains("tenantId"));
    }

    @Test
    void rejectsPipeInReferenceId() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "tenant", "ref|evil"));
    }

    /**
     * H3 follow-up (round 2): a secret-shaped value -- base64/hex blobs carry '+', '/', '=',
     * or are far longer than any real identifier needs -- is rejected by the same SAFE_IDENTIFIER
     * bound that rejects ':'/'|', not by a separate secret-detection check (no pattern can prove
     * a value is never a secret; this narrows what is POSSIBLE, it does not claim to prove it).
     */
    @Test
    void rejectsSecretShapedValues() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CloudCredentialReference(
                        CloudProvider.AWS, "tenant", "AKIAIOSFODNN7EXAMPLE/wJalrXUtnFEMI+K7MDENG+bPxRfiCY"),
                "base64/hex-shaped value with '+' and '/' must be rejected");
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "tenant", "x".repeat(129)),
                "129 chars exceeds the 128-char bound");
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "tenant", "has spaces in it"),
                "whitespace is outside the allowed charset");
    }

    /** Exactly 128 of the allowed charset is the boundary, not rejected. */
    @Test
    void acceptsExactlyTheLengthBound() {
        final String exactly128 = "a".repeat(128);
        Assertions.assertDoesNotThrow(() -> new CloudCredentialReference(CloudProvider.AWS, "tenant", exactly128));
    }

    /**
     * H3 follow-up: the rejection message itself must never echo the rejected value -- if a
     * caller accidentally passed a real secret as tenantId/referenceId, echoing it back in an
     * IllegalArgumentException's message would leak it into exactly the kind of exception/log
     * surface this whole type exists to keep secret-free.
     */
    @Test
    void rejectionMessageNeverEchoesTheRejectedValue() {
        final String sentinelSecret = "sk-sentinel-should-never-appear-in-any-message";
        final IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException.class,
                () -> new CloudCredentialReference(CloudProvider.AWS, "tenant", sentinelSecret + "/with-a-slash"));
        Assertions.assertFalse(e.getMessage().contains(sentinelSecret));
    }

    @Test
    void equalsAndHashCodeAreFieldwise() {
        final CloudCredentialReference a = new CloudCredentialReference(CloudProvider.AWS, "t1", "r1");
        final CloudCredentialReference b = new CloudCredentialReference(CloudProvider.AWS, "t1", "r1");
        final CloudCredentialReference differentTenant = new CloudCredentialReference(CloudProvider.AWS, "t2", "r1");
        final CloudCredentialReference differentProvider = new CloudCredentialReference(CloudProvider.GCP, "t1", "r1");

        Assertions.assertEquals(a, b);
        Assertions.assertEquals(a.hashCode(), b.hashCode());
        Assertions.assertNotEquals(a, differentTenant);
        Assertions.assertNotEquals(a, differentProvider);
        Assertions.assertNotEquals(a, "not a reference");
    }

    @Test
    void compareToOrdersByProviderThenTenantThenReference() {
        final CloudCredentialReference aws1 = new CloudCredentialReference(CloudProvider.AWS, "t1", "r1");
        final CloudCredentialReference aws2 = new CloudCredentialReference(CloudProvider.AWS, "t1", "r2");
        final CloudCredentialReference gcp1 = new CloudCredentialReference(CloudProvider.GCP, "t1", "r1");

        Assertions.assertTrue(aws1.compareTo(aws2) < 0);
        Assertions.assertTrue(aws1.compareTo(gcp1) < 0);
        Assertions.assertEquals(0, aws1.compareTo(new CloudCredentialReference(CloudProvider.AWS, "t1", "r1")));
    }

    @Test
    void compareToRejectsWrongType() {
        final CloudCredentialReference a = new CloudCredentialReference(CloudProvider.AWS, "t1", "r1");
        Assertions.assertThrows(IllegalArgumentException.class, () -> a.compareTo("not a reference"));
    }

    @Test
    void toStringContainsEveryFieldUnmaskedSinceNoneIsSecret() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AZURE, "tenant-9", "ref-9");
        final String rendered = ref.toString();
        Assertions.assertTrue(rendered.contains("AZURE"));
        Assertions.assertTrue(rendered.contains("tenant-9"));
        Assertions.assertTrue(rendered.contains("ref-9"));
    }

    /** M1: the README's own documented example, run verbatim, so it can never silently rot again. */
    @Test
    void theReadmeDocumentedExampleActuallyRuns() {
        final CloudCredentialReference ref =
                new CloudCredentialReference(CloudProvider.AWS, "tenant-42", "secretsmanager-prod-s3-writer");

        final CloudCredentialResolver<String> resolver = new InMemoryCloudCredentialResolver<String>()
                .register(ref, "fake-value-for-tests-only");
        final CloudCredential<String> resolved = resolver.resolve(ref);

        Assertions.assertEquals("fake-value-for-tests-only", resolved.getValue());
    }
}
