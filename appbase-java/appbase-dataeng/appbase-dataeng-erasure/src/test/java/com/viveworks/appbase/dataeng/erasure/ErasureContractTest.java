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
import com.viveworks.appbase.dataeng.subjectregistry.ErasureMechanism;
import com.viveworks.appbase.dataeng.subjectregistry.LocationClass;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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
                ErasureLegalBasis.GDPR_ART17, new ErasureScope(Set.of("profile")), fingerprint(),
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
                ErasureMechanism.CRYPTO_SHRED_WRAPPED_DEK, evidence(), RECEIVED_AT,
                EFFECTIVE_AT, ManifestEntryState.EFFECTIVE, null);
        final ErasureReceipt expected = new ErasureReceipt(
                generation, fingerprint(), ErasureStatus.COMPLETED, RECEIVED_AT, EFFECTIVE_AT,
                EFFECTIVE_AT, List.of(entry), List.of(), List.of(evidence()), false, null);

        final String json = objectMapper.writeValueAsString(expected);

        assertEquals(expected, objectMapper.readValue(json, ErasureReceipt.class));
        assertThrows(IllegalArgumentException.class, () -> new ErasureReceipt(
                generation, fingerprint(), ErasureStatus.COMPLETED, RECEIVED_AT, EFFECTIVE_AT,
                RECEIVED_AT, List.of(entry), List.of(), List.of(evidence()), false, null));
    }

    @Test
    void incompleteManifestCannotClaimCompletion() {
        final ErasureGeneration generation = generation();
        final ErasureManifestEntry incomplete = new ErasureManifestEntry(
                generation, "unknown/location", LocationClass.EXPORT,
                ErasureMechanism.PHYSICAL_PURGE, null, null, null,
                ManifestEntryState.INCOMPLETE, "unregistered location");

        assertThrows(IllegalArgumentException.class, () -> new ErasureReceipt(
                generation, fingerprint(), ErasureStatus.COMPLETED, RECEIVED_AT, RECEIVED_AT,
                RECEIVED_AT, List.of(incomplete), List.of(), List.of(), false, null));
    }

    @Test
    void missingEmptyOutageAndTimedOutPolicyAllFailClosed() {
        final ErasureRequest request = request();
        final List<ErasurePolicy> rejectedPolicies = List.of(
                ignored -> reactor.core.publisher.Mono.empty(),
                ignored -> reactor.core.publisher.Mono.error(new IllegalStateException("opa outage")),
                ignored -> reactor.core.publisher.Mono.never());

        assertAuthorizationRejected(() -> ErasurePolicyGate.evaluate(
                null, request, Duration.ofMillis(5)).block());
        for (final ErasurePolicy policy : rejectedPolicies) {
            assertAuthorizationRejected(() -> ErasurePolicyGate.evaluate(
                    policy, request, Duration.ofMillis(5)).block());
        }
    }

    @Test
    void malformedProofAndUnauthorizedRequesterShareOneFailureSurface() {
        final List<RequesterVerificationService> rejectedServices = List.of(
                (tenant, principal, proof) -> reactor.core.publisher.Mono.empty(),
                (tenant, principal, proof) -> reactor.core.publisher.Mono.error(
                        new IllegalArgumentException("malformed proof for principal")),
                (tenant, principal, proof) -> reactor.core.publisher.Mono.never());

        for (final RequesterVerificationService service : rejectedServices) {
            assertAuthorizationRejected(() -> RequesterVerificationGate.verify(
                    service, "tenant-a", "principal", "proof-ref", Duration.ofMillis(5)).block());
        }
    }

    @Test
    void samePrincipalCannotSatisfyDualApproval() {
        assertAuthorizationRejected(() -> new ErasureApproval(
                "principal", "principal", "approval-proof", RECEIVED_AT));
    }

    @Test
    void duplicateFingerprintReturnsOneReceiptAndChangedContentConflicts() {
        final ContractReceiptRepository repository = new ContractReceiptRepository();
        final ErasureRequest original = request();
        final ErasureReceipt first = repository.accept(original, generation()).block();
        final ErasureReceipt duplicate = repository.accept(original, generation()).block();
        final ErasureRequest changed = new ErasureRequest(
                original.tenantId(), original.subject(), original.requestingPrincipal(),
                original.requesterVerification(), ErasureLegalBasis.CONTRACT_END,
                new ErasureScope(Set.of("profile", "billing")),
                new ErasureRequestFingerprint("request-1", "changed-digest"),
                original.requestedAt(), original.correlationId());

        assertEquals(first, duplicate);
        assertThrows(ErasureRequestConflictException.class,
                () -> repository.accept(changed, generation()).block());
    }

    @Test
    void transitionsAndTakeoversAreMonotonicAndFenced() {
        final ErasureGeneration generation = generation();
        final ErasureClaim first = new ErasureClaim(
                generation, "worker-1", 7, RECEIVED_AT.plusSeconds(30));
        final ErasureClaim takeover = new ErasureClaim(
                generation, "worker-2", 8, RECEIVED_AT.plusSeconds(90));

        assertEquals(true, takeover.canTakeOver(first, RECEIVED_AT.plusSeconds(30)));
        assertThrows(IllegalArgumentException.class, () -> new ErasureTransition(
                generation, ErasureStatus.COMPLETED, ErasureStatus.IN_PROGRESS, 8,
                RECEIVED_AT, "stale transition"));
        assertThrows(IllegalArgumentException.class, () -> new ErasureTransition(
                generation, ErasureStatus.IN_PROGRESS, ErasureStatus.COMPLETED, 0,
                RECEIVED_AT, null));
    }

    @Test
    void cancellationIsAcceptedBeforeExecutionAndRejectedAfterItStarts() {
        assertEquals(true, ErasureStatus.RECEIVED.canTransitionTo(ErasureStatus.CANCELLED));
        assertEquals(true, ErasureStatus.VERIFYING.canTransitionTo(ErasureStatus.CANCELLED));
        assertEquals(true, ErasureStatus.AUTHORIZED.canTransitionTo(ErasureStatus.CANCELLED));
        assertEquals(false, ErasureStatus.IN_PROGRESS.canTransitionTo(ErasureStatus.CANCELLED));
        assertThrows(IllegalArgumentException.class, () -> new ErasureTransition(
                generation(), ErasureStatus.IN_PROGRESS, ErasureStatus.CANCELLED, 8,
                RECEIVED_AT, "late cancellation"));
    }

    @Test
    void processorAcknowledgementRequiresAuthenticatedEvidence() {
        assertThrows(IllegalArgumentException.class, () -> new ProcessorReceipt(
                generation(), "processor-1", ProcessorReceiptStatus.ACKNOWLEDGED,
                EFFECTIVE_AT, EFFECTIVE_AT, null, null));
        assertThrows(IllegalArgumentException.class, () -> new ProcessorReceipt(
                generation(), "processor-1", ProcessorReceiptStatus.ACKNOWLEDGED,
                EFFECTIVE_AT, EFFECTIVE_AT,
                new ErasureEvidenceReference(
                        ErasureEvidenceKind.PROCESSOR, "receipt-1", false, EFFECTIVE_AT, null),
                null));
    }

    @Test
    void metricSurfaceContainsNoTenantSubjectOrRawIdentifier() throws Exception {
        final ErasureMetricEvent metric = new ErasureMetricEvent(
                ErasureStatus.IN_PROGRESS, LocationClass.BACKUP,
                ErasureMechanism.CRYPTO_SHRED_WRAPPED_DEK, "reconciling");

        final String json = objectMapper.writeValueAsString(metric);

        assertEquals(false, json.contains("tenant"));
        assertEquals(false, json.contains("subject"));
        assertEquals(false, json.contains("person@example.test"));
    }

    private static void assertAuthorizationRejected(final org.junit.jupiter.api.function.Executable call) {
        final ErasureAuthorizationException exception =
                assertThrows(ErasureAuthorizationException.class, call);
        assertEquals("erasure authorization rejected", exception.getMessage());
    }

    private static ErasureRequest request() {
        final CanonicalSubjectRef subject = new CanonicalSubjectRef("tenant-a", "subject-17");
        return new ErasureRequest(
                "tenant-a", subject, "principal", new RequesterVerification("session", "proof-1"),
                ErasureLegalBasis.GDPR_ART17, new ErasureScope(Set.of("profile")), fingerprint(),
                RECEIVED_AT, "correlation");
    }

    private static ErasureGeneration generation() {
        return new ErasureGeneration(new CanonicalSubjectRef("tenant-a", "subject-17"), 3);
    }

    private static ErasureRequestFingerprint fingerprint() {
        return new ErasureRequestFingerprint("request-1", "digest-1");
    }

    private static ErasureEvidenceReference evidence() {
        return new ErasureEvidenceReference(
                ErasureEvidenceKind.BACKUP, "evidence-1", true, EFFECTIVE_AT, null);
    }

    private static final class ContractReceiptRepository implements ErasureReceiptRepository {
        private final Map<String, ErasureRequest> requests = new ConcurrentHashMap<>();
        private final Map<String, ErasureReceipt> receipts = new ConcurrentHashMap<>();

        @Override
        public reactor.core.publisher.Mono<ErasureReceipt> accept(
                final ErasureRequest request,
                final ErasureGeneration generation)
        {
            return reactor.core.publisher.Mono.fromCallable(() -> {
                final String key = request.requestFingerprint().idempotencyKey();
                final ErasureRequest existing = requests.putIfAbsent(key, request);
                if (existing != null) {
                    existing.requestFingerprint().assertCompatible(request.requestFingerprint());
                    return receipts.get(key);
                }
                final ErasureReceipt receipt = new ErasureReceipt(
                        generation, request.requestFingerprint(), ErasureStatus.RECEIVED,
                        request.requestedAt(), request.requestedAt(), null,
                        List.of(), List.of(), List.of(), false, null);
                receipts.put(key, receipt);
                return receipt;
            });
        }

        @Override
        public reactor.core.publisher.Mono<ErasureReceipt> get(final ErasureGeneration generation) {
            return reactor.core.publisher.Mono.error(new UnsupportedOperationException());
        }

        @Override
        public reactor.core.publisher.Mono<ErasureClaim> claim(
                final ErasureGeneration generation,
                final String claimant,
                final Duration lease)
        {
            return reactor.core.publisher.Mono.error(new UnsupportedOperationException());
        }

        @Override
        public reactor.core.publisher.Mono<ErasureReceipt> transition(
                final ErasureTransition transition)
        {
            return reactor.core.publisher.Mono.error(new UnsupportedOperationException());
        }

        @Override
        public reactor.core.publisher.Mono<ErasureReceipt> cancel(
                final ErasureGeneration generation,
                final String sanitizedReason)
        {
            return reactor.core.publisher.Mono.error(new UnsupportedOperationException());
        }

        @Override
        public reactor.core.publisher.Mono<ErasureReceipt> reconcile(
                final ErasureGeneration generation,
                final long fencingToken)
        {
            return reactor.core.publisher.Mono.error(new UnsupportedOperationException());
        }
    }
}
