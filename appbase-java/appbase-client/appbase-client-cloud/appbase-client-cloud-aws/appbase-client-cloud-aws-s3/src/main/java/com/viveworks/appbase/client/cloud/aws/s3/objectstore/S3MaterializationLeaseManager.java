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

import com.viveworks.appbase.client.cloud.aws.s3.accessor.reactive.ReactiveS3Accessor;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationAdmission;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationAuditEvent;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationAuditSink;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationCleanup;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationLease;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationLeaseException;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationLeaseManager;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationPolicyDecision;
import com.viveworks.appbase.client.cloud.storage.objectstore.MaterializationRequest;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.async.AsyncRequestBody;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * AWS S3 implementation of the provider-neutral materialization lease protocol. Admission is
 * durably audited before any S3 mutation. Exact-version copies land in a dedicated versioned,
 * KMS-encrypted staging bucket, while conditional S3 state objects provide idempotent acquisition,
 * generation fencing, and cleanup/tombstone transitions.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class S3MaterializationLeaseManager implements MaterializationLeaseManager {

    private static final String IF_MATCH = "If-Match";
    private static final String IF_NONE_MATCH = "If-None-Match";
    private static final int HTTP_CONFLICT = 409;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_PRECONDITION_FAILED = 412;
    private static final int JSON_CONTROL_LIMIT = 0x20;
    private static final int JSON_NIBBLE_SHIFT = 4;
    private static final int JSON_NIBBLE_MASK = 0x0f;
    private static final char[] JSON_HEX = "0123456789abcdef".toCharArray();

    private final MaterializationAdmission admission;
    private final MaterializationAuditSink auditSink;
    private final S3MaterializationConfiguration configuration;
    private final LeaseStorage storage;
    private final Clock clock;
    private final Supplier<String> capabilityFactory;

    /**
     * Creates the production S3-backed lease leaf.
     *
     * @param accessor established pooled reactive S3 accessor
     * @param admission deterministic policy and durable admission boundary
     * @param auditSink same durable sink used by {@code admission}, for later lifecycle outcomes
     * @param configuration deployment-owned S3/KMS/retention coordinates
     */
    public S3MaterializationLeaseManager(
            final ReactiveS3Accessor accessor,
            final MaterializationAdmission admission,
            final MaterializationAuditSink auditSink,
            final S3MaterializationConfiguration configuration)
    {
        this(
                admission,
                auditSink,
                configuration,
                new AwsLeaseStorage(accessor, configuration),
                Clock.systemUTC(),
                () -> UUID.randomUUID().toString());
    }

    S3MaterializationLeaseManager(
            final MaterializationAdmission admission,
            final MaterializationAuditSink auditSink,
            final S3MaterializationConfiguration configuration,
            final LeaseStorage storage,
            final Clock clock,
            final Supplier<String> capabilityFactory)
    {
        this.admission = Objects.requireNonNull(admission, "admission must not be null");
        this.auditSink = Objects.requireNonNull(auditSink, "auditSink must not be null");
        this.configuration = Objects.requireNonNull(
                configuration, "configuration must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.capabilityFactory = Objects.requireNonNull(
                capabilityFactory, "capabilityFactory must not be null");
    }

    @Override
    public Mono<MaterializationLease> acquire(final MaterializationRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return admission.admit(request)
                .flatMap(decision -> acquireAdmitted(request, decision));
    }

    @Override
    public Mono<MaterializationLease> renew(
            final MaterializationLease current, final Duration extension)
    {
        Objects.requireNonNull(current, "current must not be null");
        requirePositive(extension, "extension");
        final Capability capability = Capability.parse(current.getOpaqueReference());
        return storage.read(capability.correlationReference)
                .switchIfEmpty(stale(capability.correlationReference))
                .flatMap(snapshot -> renewCurrent(current, extension, capability, snapshot));
    }

    @Override
    public Mono<Void> release(
            final MaterializationLease lease, final MaterializationCleanup cleanup)
    {
        Objects.requireNonNull(lease, "lease must not be null");
        Objects.requireNonNull(cleanup, "cleanup must not be null");
        final Capability capability = Capability.parse(lease.getOpaqueReference());
        return storage.read(capability.correlationReference)
                .flatMap(snapshot -> releaseCurrent(lease, cleanup, capability, snapshot))
                .then();
    }

    private Mono<MaterializationLease> acquireAdmitted(
            final MaterializationRequest request,
            final MaterializationPolicyDecision decision)
    {
        if (request.getTargetProvider() != CloudProvider.AWS ||
                !configuration.getRegion().equals(request.getTargetRegion()))
        {
            return Mono.error(MaterializationLeaseException.unauthorized());
        }
        final String token = safeCapability(capabilityFactory.get());
        final Instant acquiredAt = clock.instant();
        final Instant expiresAt = acquiredAt.plus(decision.getEffectiveTerm());
        final String correlation = decision.getCorrelationReference();
        final String stagingKey = configuration.getStagingPrefix() +
                "objects/" + correlation + "/" + token;
        return storage.copyExactVersion(request, stagingKey, correlation)
                .flatMap(staged -> {
                    final LeaseState state = LeaseState.active(
                            correlation,
                            token,
                            acquiredAt,
                            expiresAt,
                            request.getTargetRegion(),
                            stagingKey,
                            staged.versionId);
                    return storage.create(state)
                            .map(created -> state.toLease())
                            .onErrorResume(StateConflictException.class,
                                    failure -> recoverAcquisitionConflict(decision, state));
                })
                .onErrorResume(OutcomeUnknownException.class,
                        failure -> outcomeUnknown(correlation, failure));
    }

    private Mono<MaterializationLease> recoverAcquisitionConflict(
            final MaterializationPolicyDecision decision, final LeaseState candidate)
    {
        return storage.deleteVersion(candidate)
                .onErrorResume(failure -> cleanupPending(candidate.correlationReference, failure))
                .then(storage.read(candidate.correlationReference))
                .switchIfEmpty(Mono.error(MaterializationLeaseException.conflict()))
                .flatMap(existing -> {
                    if (existing.state.isLive(clock.instant())) {
                        return audit(
                                        MaterializationAuditEvent.Kind.CONFLICT,
                                        decision.getCorrelationReference())
                                .thenReturn(existing.state.toLease());
                    }
                    return stale(decision.getCorrelationReference());
                });
    }

    private Mono<MaterializationLease> renewCurrent(
            final MaterializationLease current,
            final Duration extension,
            final Capability capability,
            final StateSnapshot snapshot)
    {
        final LeaseState state = snapshot.state;
        if (!state.matches(current, capability) || !state.isLive(clock.instant())) {
            return stale(capability.correlationReference);
        }
        final Instant absoluteLimit = state.acquiredAt.plus(
                configuration.getMaximumAbsoluteTerm());
        final Instant requestedExpiry = state.expiresAt.plus(extension);
        final Instant renewedExpiry = requestedExpiry.isAfter(absoluteLimit) ?
                absoluteLimit : requestedExpiry;
        if (!renewedExpiry.isAfter(state.expiresAt)) {
            return stale(capability.correlationReference);
        }
        final LeaseState renewed = state.renew(
                safeCapability(capabilityFactory.get()), renewedExpiry);
        return storage.replace(renewed, snapshot.etag)
                .map(updated -> renewed.toLease())
                .onErrorResume(StateConflictException.class,
                        failure -> stale(capability.correlationReference))
                .onErrorResume(OutcomeUnknownException.class,
                        failure -> outcomeUnknown(capability.correlationReference, failure));
    }

    private Mono<Void> releaseCurrent(
            final MaterializationLease lease,
            final MaterializationCleanup cleanup,
            final Capability capability,
            final StateSnapshot snapshot)
    {
        final LeaseState state = snapshot.state;
        if (state.phase == Phase.TOMBSTONE && state.matches(lease, capability)) {
            return Mono.empty();
        }
        if (!state.matches(lease, capability) || !state.isLive(clock.instant())) {
            return stale(capability.correlationReference);
        }
        final LeaseState cleaning = state.cleaning(cleanup);
        return storage.replace(cleaning, snapshot.etag)
                .flatMap(claimed -> storage.deleteVersion(cleaning)
                        .onErrorResume(failure -> cleanupPending(
                                capability.correlationReference, failure))
                        .then(storage.replace(
                                cleaning.tombstone(
                                        clock.instant().plus(
                                                configuration.getTombstoneRetention())),
                                claimed.etag))
                        .then())
                .onErrorResume(StateConflictException.class,
                        failure -> stale(capability.correlationReference))
                .onErrorResume(OutcomeUnknownException.class,
                        failure -> outcomeUnknown(capability.correlationReference, failure).then());
    }

    private <T> Mono<T> stale(final String correlationReference) {
        return audit(MaterializationAuditEvent.Kind.EXPIRED_STALE, correlationReference)
                .then(Mono.error(MaterializationLeaseException.expiredOrStale()));
    }

    private <T> Mono<T> cleanupPending(
            final String correlationReference, final Throwable failure)
    {
        return audit(MaterializationAuditEvent.Kind.CLEANUP_PENDING, correlationReference)
                .then(Mono.error(MaterializationLeaseException.cleanupPending(failure)));
    }

    private <T> Mono<T> outcomeUnknown(
            final String correlationReference, final Throwable failure)
    {
        return audit(MaterializationAuditEvent.Kind.OUTCOME_UNKNOWN, correlationReference)
                .then(Mono.error(MaterializationLeaseException.outcomeUnknown(failure)));
    }

    private Mono<Void> audit(
            final MaterializationAuditEvent.Kind kind, final String correlationReference)
    {
        return auditSink.append(new MaterializationAuditEvent(
                kind,
                correlationReference,
                MaterializationPolicyDecision.Denial.NONE,
                clock.instant()));
    }

    private static void requirePositive(final Duration value, final String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }

    private static String safeCapability(final String value) {
        return SafeIdentifiers.require(value, "capability");
    }

    static String encryptionContext(final String correlationReference) {
        Objects.requireNonNull(
                correlationReference, "correlationReference must not be null");
        final StringBuilder json = new StringBuilder();
        json.append("{\"correlation\":\"");
        appendJsonString(json, correlationReference);
        json.append("\"}");
        return Base64.getEncoder().encodeToString(
                json.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void appendJsonString(
            final StringBuilder target, final String value)
    {
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            switch (current) {
                case '"':
                    target.append("\\\"");
                    break;
                case '\\':
                    target.append("\\\\");
                    break;
                case '\b':
                    target.append("\\b");
                    break;
                case '\f':
                    target.append("\\f");
                    break;
                case '\n':
                    target.append("\\n");
                    break;
                case '\r':
                    target.append("\\r");
                    break;
                case '\t':
                    target.append("\\t");
                    break;
                default:
                    if (current < JSON_CONTROL_LIMIT) {
                        target.append("\\u00")
                                .append(JSON_HEX[
                                        (current >>> JSON_NIBBLE_SHIFT) & JSON_NIBBLE_MASK])
                                .append(JSON_HEX[current & JSON_NIBBLE_MASK]);
                    } else {
                        target.append(current);
                    }
                    break;
            }
        }
    }

    interface LeaseStorage {
        Mono<StagedObject> copyExactVersion(
                MaterializationRequest request, String stagingKey, String correlationReference);

        Mono<StateSnapshot> create(LeaseState state);

        Mono<StateSnapshot> read(String correlationReference);

        Mono<StateSnapshot> replace(LeaseState state, String expectedEtag);

        Mono<Void> deleteVersion(LeaseState state);
    }

    static final class StagedObject {
        private final String versionId;

        StagedObject(final String versionId) {
            if (versionId == null || versionId.isBlank()) {
                throw new IllegalArgumentException("versionId must not be blank");
            }
            this.versionId = versionId;
        }
    }

    static final class StateSnapshot {
        private final LeaseState state;
        private final String etag;

        StateSnapshot(final LeaseState state, final String etag) {
            this.state = Objects.requireNonNull(state, "state must not be null");
            this.etag = Objects.requireNonNull(etag, "etag must not be null");
        }
    }

    enum Phase {
        ACTIVE,
        CLEANUP,
        TOMBSTONE
    }

    static final class LeaseState {
        private static final int FORMAT_VERSION = 1;

        private final String correlationReference;
        private final String token;
        private final long generation;
        private final Instant acquiredAt;
        private final Instant expiresAt;
        private final String region;
        private final String stagingKey;
        private final String stagingVersionId;
        private final Phase phase;
        private final MaterializationCleanup cleanup;
        private final Instant tombstoneExpiresAt;

        private LeaseState(
                final String correlationReference,
                final String token,
                final long generation,
                final Instant acquiredAt,
                final Instant expiresAt,
                final String region,
                final String stagingKey,
                final String stagingVersionId,
                final Phase phase,
                final MaterializationCleanup cleanup,
                final Instant tombstoneExpiresAt)
        {
            this.correlationReference = correlationReference;
            this.token = token;
            this.generation = generation;
            this.acquiredAt = acquiredAt;
            this.expiresAt = expiresAt;
            this.region = region;
            this.stagingKey = stagingKey;
            this.stagingVersionId = stagingVersionId;
            this.phase = phase;
            this.cleanup = cleanup;
            this.tombstoneExpiresAt = tombstoneExpiresAt;
        }

        static LeaseState active(
                final String correlationReference,
                final String token,
                final Instant acquiredAt,
                final Instant expiresAt,
                final String region,
                final String stagingKey,
                final String stagingVersionId)
        {
            return new LeaseState(
                    correlationReference,
                    token,
                    1L,
                    acquiredAt,
                    expiresAt,
                    region,
                    stagingKey,
                    stagingVersionId,
                    Phase.ACTIVE,
                    null,
                    null);
        }

        LeaseState renew(final String renewedToken, final Instant renewedExpiry) {
            return new LeaseState(
                    correlationReference,
                    renewedToken,
                    generation + 1L,
                    acquiredAt,
                    renewedExpiry,
                    region,
                    stagingKey,
                    stagingVersionId,
                    Phase.ACTIVE,
                    null,
                    null);
        }

        LeaseState cleaning(final MaterializationCleanup reason) {
            return new LeaseState(
                    correlationReference,
                    token,
                    generation,
                    acquiredAt,
                    expiresAt,
                    region,
                    stagingKey,
                    stagingVersionId,
                    Phase.CLEANUP,
                    reason,
                    null);
        }

        LeaseState tombstone(final Instant retentionDeadline) {
            return new LeaseState(
                    correlationReference,
                    token,
                    generation,
                    acquiredAt,
                    expiresAt,
                    region,
                    stagingKey,
                    stagingVersionId,
                    Phase.TOMBSTONE,
                    cleanup,
                    retentionDeadline);
        }

        boolean isLive(final Instant now) {
            return phase == Phase.ACTIVE && now.isBefore(expiresAt);
        }

        boolean matches(final MaterializationLease lease, final Capability capability) {
            return correlationReference.equals(capability.correlationReference) &&
                    token.equals(capability.token) &&
                    generation == lease.getGeneration() &&
                    region.equals(lease.getRegion()) &&
                    expiresAt.equals(lease.getExpiresAt()) &&
                    lease.getProvider() == CloudProvider.AWS;
        }

        MaterializationLease toLease() {
            return new MaterializationLease(
                    correlationReference + "." + token,
                    CloudProvider.AWS,
                    region,
                    expiresAt,
                    generation);
        }

        Phase getPhase() {
            return phase;
        }

        MaterializationCleanup getCleanup() {
            return cleanup;
        }

        byte[] serialize() {
            try {
                final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (DataOutputStream output = new DataOutputStream(bytes)) {
                    output.writeInt(FORMAT_VERSION);
                    output.writeUTF(correlationReference);
                    output.writeUTF(token);
                    output.writeLong(generation);
                    output.writeLong(acquiredAt.toEpochMilli());
                    output.writeLong(expiresAt.toEpochMilli());
                    output.writeUTF(region);
                    output.writeUTF(stagingKey);
                    output.writeUTF(stagingVersionId);
                    output.writeUTF(phase.name());
                    output.writeUTF(cleanup == null ? "" : cleanup.name());
                    output.writeLong(tombstoneExpiresAt == null ?
                            Long.MIN_VALUE : tombstoneExpiresAt.toEpochMilli());
                }
                return bytes.toByteArray();
            } catch (IOException failure) {
                throw new IllegalStateException("Unable to encode materialization state", failure);
            }
        }

        static LeaseState deserialize(final byte[] bytes) {
            try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
                if (input.readInt() != FORMAT_VERSION) {
                    throw new IllegalStateException("Unsupported materialization state version");
                }
                final String correlation = input.readUTF();
                final String token = input.readUTF();
                final long generation = input.readLong();
                final Instant acquired = Instant.ofEpochMilli(input.readLong());
                final Instant expires = Instant.ofEpochMilli(input.readLong());
                final String region = input.readUTF();
                final String key = input.readUTF();
                final String versionId = input.readUTF();
                final Phase phase = Phase.valueOf(input.readUTF());
                final String cleanupName = input.readUTF();
                final long tombstoneMillis = input.readLong();
                return new LeaseState(
                        correlation,
                        token,
                        generation,
                        acquired,
                        expires,
                        region,
                        key,
                        versionId,
                        phase,
                        cleanupName.isEmpty() ? null : MaterializationCleanup.valueOf(cleanupName),
                        tombstoneMillis == Long.MIN_VALUE ?
                                null : Instant.ofEpochMilli(tombstoneMillis));
            } catch (IOException | IllegalArgumentException failure) {
                throw new IllegalStateException("Invalid materialization state", failure);
            }
        }
    }

    private static final class Capability {
        private final String correlationReference;
        private final String token;

        private Capability(final String correlationReference, final String token) {
            this.correlationReference = correlationReference;
            this.token = token;
        }

        private static Capability parse(final String opaqueReference) {
            SafeIdentifiers.require(opaqueReference, "opaqueReference");
            final int separator = opaqueReference.indexOf('.');
            if (separator < 1 || separator == opaqueReference.length() - 1) {
                throw MaterializationLeaseException.expiredOrStale();
            }
            return new Capability(
                    SafeIdentifiers.require(
                            opaqueReference.substring(0, separator), "correlationReference"),
                    SafeIdentifiers.require(opaqueReference.substring(separator + 1), "capability"));
        }
    }

    private static final class AwsLeaseStorage implements LeaseStorage {
        private final ReactiveS3Accessor accessor;
        private final S3MaterializationConfiguration configuration;

        private AwsLeaseStorage(
                final ReactiveS3Accessor accessor,
                final S3MaterializationConfiguration configuration)
        {
            this.accessor = Objects.requireNonNull(accessor, "accessor must not be null");
            this.configuration = configuration;
        }

        @Override
        public Mono<StagedObject> copyExactVersion(
                final MaterializationRequest request,
                final String stagingKey,
                final String correlationReference)
        {
            final CopyObjectRequest copy = CopyObjectRequest.builder()
                    .sourceBucket(configuration.getSourceBucket())
                    .sourceKey(request.getSourceKey())
                    .sourceVersionId(request.getSourceVersion())
                    .destinationBucket(configuration.getStagingBucket())
                    .destinationKey(stagingKey)
                    .serverSideEncryption(ServerSideEncryption.AWS_KMS)
                    .ssekmsKeyId(configuration.getKmsKeyId())
                    .ssekmsEncryptionContext(
                            S3MaterializationLeaseManager.encryptionContext(correlationReference))
                    .build();
            return accessor.command("materialization-copy", client -> client.copyObject(copy))
                    .map(AwsLeaseStorage::stagedObject)
                    .onErrorMap(AwsLeaseStorage::mapMutationFailure);
        }

        @Override
        public Mono<StateSnapshot> create(final LeaseState state) {
            return write(state, IF_NONE_MATCH, "*")
                    .onErrorMap(AwsLeaseStorage::mapConditionalFailure);
        }

        @Override
        public Mono<StateSnapshot> read(final String correlationReference) {
            final GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(configuration.getStagingBucket())
                    .key(stateKey(correlationReference))
                    .build();
            return accessor.command(
                            "materialization-state-read",
                            client -> client.getObject(request, AsyncResponseTransformer.toBytes()))
                    .map(AwsLeaseStorage::snapshot)
                    .onErrorResume(AwsLeaseStorage::isNotFound, failure -> Mono.empty());
        }

        @Override
        public Mono<StateSnapshot> replace(
                final LeaseState state, final String expectedEtag)
        {
            return write(state, IF_MATCH, expectedEtag)
                    .onErrorMap(AwsLeaseStorage::mapConditionalFailure);
        }

        @Override
        public Mono<Void> deleteVersion(final LeaseState state) {
            final DeleteObjectRequest request = DeleteObjectRequest.builder()
                    .bucket(configuration.getStagingBucket())
                    .key(state.stagingKey)
                    .versionId(state.stagingVersionId)
                    .build();
            return accessor.command(
                            "materialization-version-delete",
                            client -> client.deleteObject(request))
                    .then()
                    .onErrorMap(AwsLeaseStorage::mapMutationFailure);
        }

        private Mono<StateSnapshot> write(
                final LeaseState state, final String condition, final String value)
        {
            final PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(configuration.getStagingBucket())
                    .key(stateKey(state.correlationReference))
                    .serverSideEncryption(ServerSideEncryption.AWS_KMS)
                    .ssekmsKeyId(configuration.getKmsKeyId())
                    .ssekmsEncryptionContext(S3MaterializationLeaseManager.encryptionContext(
                            state.correlationReference))
                    .overrideConfiguration(builder -> builder.putHeader(condition, value))
                    .build();
            return accessor.command(
                            "materialization-state-write",
                            client -> client.putObject(
                                    request, AsyncRequestBody.fromBytes(state.serialize())))
                    .map(response -> new StateSnapshot(state, requireEtag(response)));
        }

        private String stateKey(final String correlationReference) {
            return configuration.getStagingPrefix() + "leases/" + correlationReference;
        }

        private static StagedObject stagedObject(final CopyObjectResponse response) {
            if (response.versionId() == null || response.versionId().isBlank()) {
                throw new IllegalStateException(
                        "Dedicated staging bucket did not return an object version");
            }
            return new StagedObject(response.versionId());
        }

        private static StateSnapshot snapshot(
                final ResponseBytes<GetObjectResponse> response)
        {
            return new StateSnapshot(
                    LeaseState.deserialize(response.asByteArray()),
                    Objects.requireNonNull(response.response().eTag(), "state ETag must not be null"));
        }

        private static String requireEtag(final PutObjectResponse response) {
            return Objects.requireNonNull(response.eTag(), "state ETag must not be null");
        }

        private static Throwable mapConditionalFailure(final Throwable failure) {
            if (hasStatus(failure, HTTP_CONFLICT) ||
                    hasStatus(failure, HTTP_PRECONDITION_FAILED))
            {
                return new StateConflictException(failure);
            }
            return mapMutationFailure(failure);
        }

        private static Throwable mapMutationFailure(final Throwable failure) {
            return hasCause(failure, TimeoutException.class) ?
                    new OutcomeUnknownException(failure) : failure;
        }

        private static boolean isNotFound(final Throwable failure) {
            return hasStatus(failure, HTTP_NOT_FOUND);
        }

        private static boolean hasStatus(final Throwable failure, final int expected) {
            Throwable current = failure;
            while (current != null) {
                if (current instanceof S3Exception &&
                        ((S3Exception) current).statusCode() == expected)
                {
                    return true;
                }
                current = current.getCause();
            }
            return false;
        }

        private static boolean hasCause(
                final Throwable failure, final Class<? extends Throwable> expected)
        {
            Throwable current = failure;
            while (current != null) {
                if (expected.isInstance(current)) {
                    return true;
                }
                current = current.getCause();
            }
            return false;
        }
    }

    static final class StateConflictException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        StateConflictException(final Throwable cause) {
            super("Conditional materialization state change was rejected", cause);
        }
    }

    static final class OutcomeUnknownException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        OutcomeUnknownException(final Throwable cause) {
            super("Materialization state mutation outcome is unknown", cause);
        }
    }
}
