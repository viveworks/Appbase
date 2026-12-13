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

package com.viveworks.appbase.dataeng.subjectregistry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SubjectIdentityContractTest {
    private static final Instant CAPTURED_AT = Instant.parse("2026-12-13T07:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void canonicalIdentityRoundTripsWithoutLosingTenantAuthority() throws Exception {
        final CanonicalSubjectRef expected = new CanonicalSubjectRef("tenant-a", "subject-17");

        final String json = objectMapper.writeValueAsString(expected);

        assertEquals(expected, objectMapper.readValue(json, CanonicalSubjectRef.class));
    }

    @Test
    void generationMustBePositiveAndSubjectBound() {
        final CanonicalSubjectRef subject = new CanonicalSubjectRef("tenant-a", "subject-17");

        assertThrows(IllegalArgumentException.class, () -> new ErasureGeneration(subject, 0));
        assertThrows(NullPointerException.class, () -> new ErasureGeneration(null, 1));
    }

    @Test
    void rawIdentifierNeverPrintsSensitiveValue() {
        final RawSubjectIdentifier identifier =
                new RawSubjectIdentifier("email", "customer-directory", "person@example.test");

        assertFalse(identifier.toString().contains("person@example.test"));
    }

    @Test
    void identityRejectsBlankAuthority() {
        assertThrows(IllegalArgumentException.class, () -> new CanonicalSubjectRef(" ", "subject"));
        assertThrows(IllegalArgumentException.class, () -> new CanonicalSubjectRef("tenant", " "));
    }

    @Test
    void aliasHistoryRoundTripsWithoutRawIdentifierMaterial() throws Exception {
        final CanonicalSubjectRef subject = new CanonicalSubjectRef("tenant-a", "subject-17");
        final AliasHistoryEntry expected = new AliasHistoryEntry(
                new SubjectAlias("tenant-a", "alias-hash-1"), subject, AliasOperation.MERGED,
                new ErasureGeneration(subject, 3), CAPTURED_AT);

        final String json = objectMapper.writeValueAsString(expected);

        assertFalse(json.contains("person@example.test"));
        assertEquals(expected, objectMapper.readValue(json, AliasHistoryEntry.class));
        assertThrows(IllegalArgumentException.class, () -> new AliasHistoryEntry(
                new SubjectAlias("tenant-b", "alias-hash-1"), subject, AliasOperation.MERGED,
                new ErasureGeneration(subject, 3), CAPTURED_AT));
    }

    @Test
    void locationRegistrationRequiresMechanismSpecificEvidence() {
        final ErasureGeneration generation = generation(3);

        assertThrows(NullPointerException.class, () -> new SubjectLocationRegistration(
                generation, "location-1", LocationClass.PRIMARY,
                ErasureMechanism.CRYPTO_SHRED_WRAPPED_DEK, null, null, null, List.of(),
                ControlVerificationState.VERIFIED));
        assertThrows(IllegalArgumentException.class, () -> new SubjectLocationRegistration(
                generation, "view-1", LocationClass.MATERIALIZED_VIEW,
                ErasureMechanism.REMATERIALIZE, null, null, null, List.of(),
                ControlVerificationState.VERIFIED));
        assertThrows(NullPointerException.class, () -> new SubjectLocationRegistration(
                generation, "processor-1", LocationClass.EXTERNAL_PROCESSOR,
                ErasureMechanism.DOWNSTREAM_PROCESSOR_NOTICE, null, null, null, List.of(),
                ControlVerificationState.VERIFIED));
    }

    @Test
    void snapshotRejectsForeignGenerationAndFutureAliasHistory() {
        final ErasureGeneration generation = generation(3);
        final SubjectLocationRegistration location = new SubjectLocationRegistration(
                generation, "location-1", LocationClass.PRIMARY,
                ErasureMechanism.CRYPTO_SHRED_WRAPPED_DEK, "wrapped-dek-1", null, null,
                List.of(new BackupBound("backup-1", CAPTURED_AT.plusSeconds(60), CAPTURED_AT)),
                ControlVerificationState.VERIFIED);
        final AliasHistoryEntry futureAlias = new AliasHistoryEntry(
                new SubjectAlias("tenant-a", "alias-hash-1"), generation.subject(),
                AliasOperation.SPLIT, generation(4), CAPTURED_AT);

        assertThrows(IllegalArgumentException.class, () -> new SubjectRegistrySnapshot(
                generation, CAPTURED_AT, List.of(location), List.of(futureAlias)));
    }

    @Test
    void staleRestoreFailsWithOneNonDisclosingSurface() {
        final SubjectRegistryService registry = new UnsupportedRegistry();

        final GenerationFenceViolationException exception = assertThrows(
                GenerationFenceViolationException.class,
                () -> registry.validateRestore(generation(2), generation(3)));

        assertEquals("operation rejected by generation fence", exception.getMessage());
    }

    @Test
    void resolutionFailuresDoNotDiscloseForeignSubjectExistence() {
        final RawSubjectIdentifier raw =
                new RawSubjectIdentifier("email", "customer-directory", "person@example.test");
        final List<SubjectResolutionService> rejectedServices = List.of(
                (tenant, identifier) -> reactor.core.publisher.Mono.empty(),
                (tenant, identifier) -> reactor.core.publisher.Mono.error(
                        new IllegalStateException("ambiguous subject-17")),
                (tenant, identifier) -> reactor.core.publisher.Mono.just(
                        new CanonicalSubjectRef("foreign-tenant", "subject-17")),
                (tenant, identifier) -> reactor.core.publisher.Mono.never());

        for (final SubjectResolutionService service : rejectedServices) {
            final SubjectResolutionException exception = assertThrows(
                    SubjectResolutionException.class,
                    () -> SubjectResolutionGate.resolve(
                            service, "tenant-a", raw, Duration.ofMillis(5)).block());
            assertEquals("subject resolution rejected", exception.getMessage());
        }
    }

    private static ErasureGeneration generation(final long value) {
        return new ErasureGeneration(new CanonicalSubjectRef("tenant-a", "subject-17"), value);
    }

    private static final class UnsupportedRegistry implements SubjectRegistryService {
        @Override
        public ErasureGeneration allocateGeneration(
                final CanonicalSubjectRef subject,
                final long expectedCurrentGeneration)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public SubjectLocationRegistration registerWrite(
                final SubjectLocationRegistration registration)
        {
            throw new UnsupportedOperationException();
        }

        @Override
        public AliasHistoryEntry recordAliasChange(final AliasHistoryEntry entry) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SubjectRegistrySnapshot snapshot(final ErasureGeneration generation) {
            throw new UnsupportedOperationException();
        }
    }
}
