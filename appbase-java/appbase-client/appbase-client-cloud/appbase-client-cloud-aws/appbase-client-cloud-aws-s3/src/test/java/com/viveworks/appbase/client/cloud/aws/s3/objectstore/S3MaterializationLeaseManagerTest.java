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

package com.viveworks.appbase.client.cloud.aws.s3.objectstore;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.storage.objectstore.ConfiguredMaterializationPolicy;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationAdmission;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationAuditEvent;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationAuditSink;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationCleanup;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationLease;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationLeaseException;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationPolicyConfiguration;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationRequest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Tests the deterministic S3 materialization lease state machine. */
class S3MaterializationLeaseManagerTest {

    private static final char CONTROL_ONE = 1;
    private static final Instant NOW = Instant.parse("2026-12-25T14:00:00Z");

    @Test
    void durableAdmissionPrecedesExactVersionCopyAndConditionalAcquisition() {
        final List<String> events = new ArrayList<>();
        final Fixture fixture = fixture(events);

        final MaterializationLease lease = fixture.manager.acquire(request()).block();

        Assertions.assertNotNull(lease);
        Assertions.assertEquals(CloudProvider.AWS, lease.getProvider());
        Assertions.assertEquals(1L, lease.getGeneration());
        Assertions.assertEquals(List.of("audit:ADMIT", "copy:source-v1", "create"), events);
        Assertions.assertEquals(
                S3MaterializationLeaseManager.Phase.ACTIVE,
                fixture.storage.current.getPhase());
    }

    @Test
    void matchingConcurrentAcquisitionReturnsExistingLeaseAndCleansCandidateVersion() {
        final List<String> events = new ArrayList<>();
        final Fixture fixture = fixture(events);
        final MaterializationLease first = fixture.manager.acquire(request()).block();

        final MaterializationLease repeated = fixture.manager.acquire(request()).block();

        Assertions.assertEquals(first, repeated);
        Assertions.assertEquals(2L, events.stream().filter("copy:source-v1"::equals).count());
        Assertions.assertTrue(events.contains("delete-version"));
        Assertions.assertEquals(MaterializationAuditEvent.Kind.CONFLICT,
                fixture.sink.events.get(fixture.sink.events.size() - 1).getKind());
    }

    @Test
    void renewalRotatesCapabilityAndOldGenerationIsFencedWithDurableAudit() {
        final List<String> events = new ArrayList<>();
        final Fixture fixture = fixture(events);
        final MaterializationLease first = fixture.manager.acquire(request()).block();

        final MaterializationLease renewed = fixture.manager.renew(
                first, Duration.ofMinutes(5)).block();

        Assertions.assertNotNull(renewed);
        Assertions.assertNotEquals(first.getOpaqueReference(), renewed.getOpaqueReference());
        Assertions.assertEquals(2L, renewed.getGeneration());
        StepVerifier.create(fixture.manager.renew(first, Duration.ofMinutes(1)))
                .expectErrorSatisfies(failure -> {
                    Assertions.assertInstanceOf(MaterializationLeaseException.class, failure);
                    Assertions.assertEquals(
                            MaterializationLeaseException.Kind.EXPIRED_OR_STALE,
                            ((MaterializationLeaseException) failure).getKind());
                })
                .verify();
        Assertions.assertEquals(MaterializationAuditEvent.Kind.EXPIRED_STALE,
                fixture.sink.events.get(fixture.sink.events.size() - 1).getKind());
    }

    @Test
    void renewalClampsAtAbsoluteTermAndRejectsNoAdvance() {
        final Fixture fixture = fixture(new ArrayList<>());
        final MaterializationLease first = fixture.manager.acquire(request()).block();

        final MaterializationLease clamped = fixture.manager.renew(
                first, Duration.ofDays(1)).block();

        Assertions.assertNotNull(clamped);
        Assertions.assertEquals(NOW.plus(Duration.ofHours(24)), clamped.getExpiresAt());
        StepVerifier.create(fixture.manager.renew(clamped, Duration.ofMinutes(1)))
                .expectErrorSatisfies(failure -> {
                    Assertions.assertInstanceOf(MaterializationLeaseException.class, failure);
                    Assertions.assertEquals(
                            MaterializationLeaseException.Kind.EXPIRED_OR_STALE,
                            ((MaterializationLeaseException) failure).getKind());
                })
                .verify();
        Assertions.assertEquals(MaterializationAuditEvent.Kind.EXPIRED_STALE,
                fixture.sink.events.get(fixture.sink.events.size() - 1).getKind());
    }

    @Test
    void kmsEncryptionContextDefensivelyEscapesJsonContent() {
        final String encoded = S3MaterializationLeaseManager.encryptionContext(
                "quote\"-slash\\-line\n-control" + CONTROL_ONE);

        Assertions.assertEquals(
                "{\"correlation\":\"quote\\\"-slash\\\\-line\\n-control\\u0001\"}",
                new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8));
    }

    @Test
    void cancellationClaimsCleanupDeletesExactVersionAndRetainsTombstone() {
        final List<String> events = new ArrayList<>();
        final Fixture fixture = fixture(events);
        final Sinks.One<Void> operationSubscribed = Sinks.one();

        StepVerifier.create(fixture.manager.withLease(
                        request(),
                        ignored -> Mono.never().doOnSubscribe(subscription ->
                                operationSubscribed.tryEmitEmpty())))
                .then(() -> operationSubscribed.asMono().block(Duration.ofSeconds(1)))
                .thenCancel()
                .verify();
        fixture.storage.tombstoneStored.asMono().block(Duration.ofSeconds(1));

        Assertions.assertEquals(
                S3MaterializationLeaseManager.Phase.TOMBSTONE,
                fixture.storage.current.getPhase());
        Assertions.assertEquals(
                MaterializationCleanup.CANCELLED,
                fixture.storage.current.getCleanup());
        Assertions.assertTrue(events.contains("replace:CLEANUP"));
        Assertions.assertTrue(events.contains("delete-version"));
        Assertions.assertTrue(events.contains("replace:TOMBSTONE"));
    }

    private static Fixture fixture(final List<String> events) {
        final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        final RecordingAuditSink sink = new RecordingAuditSink(events);
        final MaterializationAdmission admission = new MaterializationAdmission(
                policy(), sink, clock);
        final FakeLeaseStorage storage = new FakeLeaseStorage(events);
        final AtomicInteger tokens = new AtomicInteger();
        final S3MaterializationConfiguration configuration =
                new S3MaterializationConfiguration(
                        "source-bucket",
                        "staging-bucket",
                        "materialization",
                        "ca-central-1",
                        "kms-key-1");
        final S3MaterializationLeaseManager manager = new S3MaterializationLeaseManager(
                admission,
                sink,
                configuration,
                storage,
                clock,
                () -> "token-" + tokens.incrementAndGet());
        return new Fixture(manager, storage, sink);
    }

    private static ConfiguredMaterializationPolicy policy() {
        final MaterializationPolicyConfiguration tenant =
                new MaterializationPolicyConfiguration(
                        "policy-v1",
                        Set.of(CloudProvider.AWS),
                        Set.of("ca-central-1"),
                        Set.of("vision-moderation"),
                        Duration.ofHours(1),
                        false);
        return new ConfiguredMaterializationPolicy(Map.of("tenant-a", tenant));
    }

    private static MaterializationRequest request() {
        return new MaterializationRequest(
                "tenant-a",
                "private/object.png",
                "source-v1",
                CloudProvider.AWS,
                "ca-central-1",
                "ca-central-1",
                "vision-moderation",
                "consent-42",
                Duration.ofMinutes(10),
                false);
    }

    private static final class Fixture {
        private final S3MaterializationLeaseManager manager;
        private final FakeLeaseStorage storage;
        private final RecordingAuditSink sink;

        private Fixture(
                final S3MaterializationLeaseManager manager,
                final FakeLeaseStorage storage,
                final RecordingAuditSink sink)
        {
            this.manager = manager;
            this.storage = storage;
            this.sink = sink;
        }
    }

    private static final class RecordingAuditSink implements MaterializationAuditSink {
        private final List<String> order;
        private final List<MaterializationAuditEvent> events = new ArrayList<>();

        private RecordingAuditSink(final List<String> order) {
            this.order = order;
        }

        @Override
        public Mono<Void> append(final MaterializationAuditEvent event) {
            return Mono.fromRunnable(() -> {
                events.add(event);
                order.add("audit:" + event.getKind());
            });
        }
    }

    private static final class FakeLeaseStorage
            implements S3MaterializationLeaseManager.LeaseStorage
    {
        private final List<String> events;
        private final AtomicInteger etags = new AtomicInteger();
        private final Sinks.One<Void> tombstoneStored = Sinks.one();
        private S3MaterializationLeaseManager.LeaseState current;
        private String currentEtag;

        private FakeLeaseStorage(final List<String> events) {
            this.events = events;
        }

        @Override
        public Mono<S3MaterializationLeaseManager.StagedObject> copyExactVersion(
                final MaterializationRequest request,
                final String stagingKey,
                final String correlationReference)
        {
            return Mono.fromSupplier(() -> {
                events.add("copy:" + request.getSourceVersion());
                return new S3MaterializationLeaseManager.StagedObject(
                        "staged-version-" + etags.incrementAndGet());
            });
        }

        @Override
        public Mono<S3MaterializationLeaseManager.StateSnapshot> create(
                final S3MaterializationLeaseManager.LeaseState state)
        {
            return Mono.defer(() -> {
                events.add("create");
                if (current != null) {
                    return Mono.error(new S3MaterializationLeaseManager.StateConflictException(
                            new IllegalStateException("exists")));
                }
                return store(state);
            });
        }

        @Override
        public Mono<S3MaterializationLeaseManager.StateSnapshot> read(
                final String correlationReference)
        {
            return current == null ? Mono.empty() :
                    Mono.just(new S3MaterializationLeaseManager.StateSnapshot(
                            current, currentEtag));
        }

        @Override
        public Mono<S3MaterializationLeaseManager.StateSnapshot> replace(
                final S3MaterializationLeaseManager.LeaseState state,
                final String expectedEtag)
        {
            return Mono.defer(() -> {
                if (!expectedEtag.equals(currentEtag)) {
                    return Mono.error(new S3MaterializationLeaseManager.StateConflictException(
                            new IllegalStateException("stale etag")));
                }
                events.add("replace:" + state.getPhase());
                return store(state);
            });
        }

        @Override
        public Mono<Void> deleteVersion(
                final S3MaterializationLeaseManager.LeaseState state)
        {
            return Mono.fromRunnable(() -> events.add("delete-version"));
        }

        private Mono<S3MaterializationLeaseManager.StateSnapshot> store(
                final S3MaterializationLeaseManager.LeaseState state)
        {
            current = state;
            currentEtag = "etag-" + etags.incrementAndGet();
            if (state.getPhase() == S3MaterializationLeaseManager.Phase.TOMBSTONE) {
                tombstoneStored.tryEmitEmpty();
            }
            return Mono.just(new S3MaterializationLeaseManager.StateSnapshot(
                    current, currentEtag));
        }
    }
}
