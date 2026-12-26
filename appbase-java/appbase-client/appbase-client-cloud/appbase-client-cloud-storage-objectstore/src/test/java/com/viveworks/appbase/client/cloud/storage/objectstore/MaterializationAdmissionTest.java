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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MaterializationAdmissionTest {

    private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");

    @Test
    void exactSourceVersionAndTenantParticipateInSanitizedFingerprint() {
        final ConfiguredMaterializationPolicy policy = policy(true);

        final MaterializationPolicyDecision first = policy.decide(request(
                "tenant-a", "version-1", "ca-central-1", "ca-central-1", false));
        final MaterializationPolicyDecision repeated = policy.decide(request(
                "tenant-a", "version-1", "ca-central-1", "ca-central-1", false));
        final MaterializationPolicyDecision nextVersion = policy.decide(request(
                "tenant-a", "version-2", "ca-central-1", "ca-central-1", false));
        final MaterializationPolicyDecision otherTenant = policy.decide(request(
                "tenant-b", "version-1", "ca-central-1", "ca-central-1", false));

        Assertions.assertTrue(first.isAdmitted());
        Assertions.assertEquals(first.getCorrelationReference(), repeated.getCorrelationReference());
        Assertions.assertNotEquals(first.getCorrelationReference(), nextVersion.getCorrelationReference());
        Assertions.assertNotEquals(first.getCorrelationReference(), otherTenant.getCorrelationReference());
        Assertions.assertEquals(MaterializationPolicyDecision.Denial.TENANT, otherTenant.getDenial());
    }

    @Test
    void crossRegionNeedsRequestAndConfiguredApproval() {
        final MaterializationPolicyDecision requestDenied = policy(true).decide(request(
                "tenant-a", "version-1", "ca-central-1", "us-east-1", false));
        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.CROSS_REGION, requestDenied.getDenial());

        final MaterializationPolicyDecision policyDenied = policy(false).decide(request(
                "tenant-a", "version-1", "ca-central-1", "us-east-1", true));
        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.CROSS_REGION, policyDenied.getDenial());

        final MaterializationPolicyDecision admitted = policy(true).decide(request(
                "tenant-a", "version-1", "ca-central-1", "us-east-1", true));
        Assertions.assertTrue(admitted.isAdmitted());
    }

    @Test
    void providerRegionPurposeAndTermAreSelectedFromConfiguration() {
        final ConfiguredMaterializationPolicy policy = policy(true);

        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.PROVIDER,
                policy.decide(configuredRequest(
                        CloudProvider.GCP, "ca-central-1", "vision-moderation", Duration.ofMinutes(10)))
                        .getDenial());
        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.REGION,
                policy.decide(configuredRequest(
                        CloudProvider.AWS, "eu-west-1", "vision-moderation", Duration.ofMinutes(10)))
                        .getDenial());
        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.PURPOSE,
                policy.decide(configuredRequest(
                        CloudProvider.AWS, "ca-central-1", "translation", Duration.ofMinutes(10)))
                        .getDenial());
        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.TERM,
                policy.decide(configuredRequest(
                        CloudProvider.AWS, "ca-central-1", "vision-moderation", Duration.ofMinutes(31)))
                        .getDenial());
    }

    @Test
    void deterministicConfigSelectionAuditsAdmitAndSanitizedLaterOutcomes() {
        final RecordingAuditSink sink = new RecordingAuditSink();
        final MaterializationAdmission admission = new MaterializationAdmission(
                policy(true), sink, Clock.fixed(NOW, ZoneOffset.UTC));

        final MaterializationPolicyDecision decision = admission.admit(request(
                "tenant-a", "version-1", "ca-central-1", "ca-central-1", false)).block();
        admission.record(MaterializationAuditEvent.Kind.CONFLICT, decision).block();
        admission.record(MaterializationAuditEvent.Kind.EXPIRED_STALE, decision).block();
        admission.record(MaterializationAuditEvent.Kind.CLEANUP_PENDING, decision).block();
        admission.record(MaterializationAuditEvent.Kind.OUTCOME_UNKNOWN, decision).block();

        Assertions.assertEquals("policy-v1", decision.getPolicyReference());
        Assertions.assertEquals(Duration.ofMinutes(10), decision.getEffectiveTerm());
        Assertions.assertEquals(List.of(
                MaterializationAuditEvent.Kind.ADMIT,
                MaterializationAuditEvent.Kind.CONFLICT,
                MaterializationAuditEvent.Kind.EXPIRED_STALE,
                MaterializationAuditEvent.Kind.CLEANUP_PENDING,
                MaterializationAuditEvent.Kind.OUTCOME_UNKNOWN),
                sink.events.stream().map(MaterializationAuditEvent::getKind).toList());
        final String auditText = sink.events.toString();
        Assertions.assertFalse(auditText.contains("tenant-a"));
        Assertions.assertFalse(auditText.contains("private/object.png"));
        Assertions.assertFalse(auditText.contains("version-1"));
        Assertions.assertFalse(auditText.contains("consent-42"));
        Assertions.assertFalse(auditText.contains("s3://"));
    }

    @Test
    void denialIsDurablyAuditedBeforeSanitizedFailure() {
        final RecordingAuditSink sink = new RecordingAuditSink();
        final MaterializationAdmission admission = new MaterializationAdmission(
                policy(true), sink, Clock.fixed(NOW, ZoneOffset.UTC));

        StepVerifier.create(admission.admit(request(
                        "tenant-b", "version-1", "ca-central-1", "ca-central-1", false)))
                .expectErrorSatisfies(failure -> {
                    Assertions.assertInstanceOf(MaterializationLeaseException.class, failure);
                    Assertions.assertEquals(
                            MaterializationLeaseException.Kind.UNAUTHORIZED,
                            ((MaterializationLeaseException) failure).getKind());
                    Assertions.assertFalse(failure.getMessage().contains("tenant-b"));
                })
                .verify();

        Assertions.assertEquals(1, sink.events.size());
        Assertions.assertEquals(MaterializationAuditEvent.Kind.DENY, sink.events.get(0).getKind());
        Assertions.assertEquals(
                MaterializationPolicyDecision.Denial.TENANT, sink.events.get(0).getDenial());
    }

    @Test
    void admissionDoesNotEscapeWhenDurableAuditAcceptanceFails() {
        final MaterializationAuditSink unavailable = event ->
                Mono.error(new IllegalStateException("durable audit unavailable"));
        final MaterializationAdmission admission = new MaterializationAdmission(
                policy(true), unavailable, Clock.fixed(NOW, ZoneOffset.UTC));

        StepVerifier.create(admission.admit(request(
                        "tenant-a", "version-1", "ca-central-1", "ca-central-1", false)))
                .expectErrorMessage("durable audit unavailable")
                .verify();
    }

    private static ConfiguredMaterializationPolicy policy(final boolean allowCrossRegion) {
        final MaterializationPolicyConfiguration configuration =
                new MaterializationPolicyConfiguration(
                        "policy-v1",
                        Set.of(CloudProvider.AWS),
                        Set.of("ca-central-1", "us-east-1"),
                        Set.of("vision-moderation"),
                        Duration.ofMinutes(30),
                        allowCrossRegion);
        return new ConfiguredMaterializationPolicy(Map.of("tenant-a", configuration));
    }

    private static MaterializationRequest request(
            final String tenant,
            final String sourceVersion,
            final String sourceRegion,
            final String targetRegion,
            final boolean crossRegionAllowed)
    {
        return new MaterializationRequest(
                tenant,
                "private/object.png",
                sourceVersion,
                CloudProvider.AWS,
                sourceRegion,
                targetRegion,
                "vision-moderation",
                "consent-42",
                Duration.ofMinutes(10),
                crossRegionAllowed);
    }

    private static MaterializationRequest configuredRequest(
            final CloudProvider provider,
            final String targetRegion,
            final String purpose,
            final Duration term)
    {
        return new MaterializationRequest(
                "tenant-a",
                "private/object.png",
                "version-1",
                provider,
                targetRegion,
                targetRegion,
                purpose,
                "consent-42",
                term,
                false);
    }

    private static final class RecordingAuditSink implements MaterializationAuditSink {

        private final List<MaterializationAuditEvent> events = new ArrayList<>();

        @Override
        public Mono<Void> append(final MaterializationAuditEvent event) {
            events.add(event);
            return Mono.empty();
        }
    }
}
