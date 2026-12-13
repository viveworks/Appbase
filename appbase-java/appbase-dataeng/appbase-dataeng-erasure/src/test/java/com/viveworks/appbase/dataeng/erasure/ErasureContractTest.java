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

package com.viveworks.appbase.dataeng.erasure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.viveworks.appbase.dataeng.subjectregistry.CanonicalSubjectRef;
import com.viveworks.appbase.dataeng.subjectregistry.ErasureGeneration;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ErasureContractTest {
    private static final Instant RECEIVED_AT = Instant.parse("2026-12-13T06:00:00Z");
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-12-20T06:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void requestRejectsCallerOverriddenTenant() {
        final CanonicalSubjectRef subject = new CanonicalSubjectRef("tenant-a", "subject-17");

        assertThrows(IllegalArgumentException.class, () -> new ErasureRequest(
                "tenant-b", subject, "principal", new RequesterVerification("session", "proof-1"),
                ErasureLegalBasis.GDPR_ART17, new ErasureScope(Set.of("profile")), "fingerprint",
                RECEIVED_AT, "correlation"));
    }

    @Test
    void policyOutcomeShapeFailsClosed() {
        assertThrows(IllegalArgumentException.class, () -> new ErasurePolicyDecision(
                ErasurePolicyOutcome.PARTIAL_EXCEPTION, "statutory exception", null, null,
                List.of(), false));
        assertThrows(IllegalArgumentException.class, () -> new ErasurePolicyDecision(
                ErasurePolicyOutcome.ALLOWED, "unexpected", null, null, List.of(), false));
    }

    @Test
    void completedReceiptRequiresLatestTerminalManifestEvidence() throws Exception {
        final ErasureGeneration generation = generation();
        final ErasureManifestEntry entry = new ErasureManifestEntry(
                generation, "registry/location-1", LocationClass.BACKUP,
                ErasureMechanism.CRYPTO_SHRED_WRAPPED_DEK, "evidence-1", RECEIVED_AT,
                EFFECTIVE_AT, ManifestEntryState.EFFECTIVE, null);
        final ErasureReceipt expected = new ErasureReceipt(
                generation, "fingerprint", ErasureStatus.COMPLETED, RECEIVED_AT, EFFECTIVE_AT,
                EFFECTIVE_AT, List.of(entry), List.of("evidence-1"), false, null);

        final String json = objectMapper.writeValueAsString(expected);

        assertEquals(expected, objectMapper.readValue(json, ErasureReceipt.class));
        assertThrows(IllegalArgumentException.class, () -> new ErasureReceipt(
                generation, "fingerprint", ErasureStatus.COMPLETED, RECEIVED_AT, EFFECTIVE_AT,
                RECEIVED_AT, List.of(entry), List.of("evidence-1"), false, null));
    }

    @Test
    void incompleteManifestCannotClaimCompletion() {
        final ErasureGeneration generation = generation();
        final ErasureManifestEntry incomplete = new ErasureManifestEntry(
                generation, "unknown/location", LocationClass.EXPORT,
                ErasureMechanism.PHYSICAL_PURGE, null, null, null,
                ManifestEntryState.INCOMPLETE, "unregistered location");

        assertThrows(IllegalArgumentException.class, () -> new ErasureReceipt(
                generation, "fingerprint", ErasureStatus.COMPLETED, RECEIVED_AT, RECEIVED_AT,
                RECEIVED_AT, List.of(incomplete), List.of(), false, null));
    }

    private static ErasureGeneration generation() {
        return new ErasureGeneration(new CanonicalSubjectRef("tenant-a", "subject-17"), 3);
    }
}
