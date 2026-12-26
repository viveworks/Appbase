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

package com.viveworks.appbase.client.cloud.identity;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Deterministic neutral fake for local/unit validation and provider contract fixtures. It stores
 * only SHA-256 bearer fingerprints, applies the same policy gates provider leaves must apply, and
 * performs validation lazily on subscriber demand.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class InMemoryIdentityValidator implements IdentityValidator {

    private static final int BYTE_MASK = 0xff;
    private static final int MAX_TEXT_LENGTH = 2048;

    private final Clock clock;
    private final ConcurrentMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Set<String>> activeKeys = new ConcurrentHashMap<>();
    private final AtomicLong validationCount = new AtomicLong();

    public InMemoryIdentityValidator() {
        this(Clock.systemUTC());
    }

    public InMemoryIdentityValidator(final Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock must not be null");
        }
        this.clock = clock;
    }

    /**
     * Registers one deterministic token fixture. Bearer material is reduced to a fingerprint
     * before retention; every other field is finite and sanitized by its public model boundary.
     *
     * @param token opaque bearer fixture
     * @param tenantId tenant scope
     * @param connectionId connection scope
     * @param issuer exact token issuer
     * @param audience exact token audience
     * @param algorithm signing algorithm
     * @param keyId verification-key identifier
     * @param tokenType exact token type
     * @param issuedAt token issue time
     * @param notBefore earliest valid time
     * @param expiresAt token expiry time
     * @param signatureValid whether deterministic signature verification succeeds
     * @param identity sanitized identity returned after validation
     * @return this validator
     * @throws IllegalArgumentException if required values are absent, unsafe, or temporally unordered
     */
    public InMemoryIdentityValidator register(
            final IdentityToken token,
            final String tenantId,
            final String connectionId,
            final String issuer,
            final String audience,
            final String algorithm,
            final String keyId,
            final String tokenType,
            final Instant issuedAt,
            final Instant notBefore,
            final Instant expiresAt,
            final boolean signatureValid,
            final ValidatedIdentity identity)
    {
        if (token == null || issuedAt == null || notBefore == null || expiresAt == null || identity == null) {
            throw new IllegalArgumentException("token, time bounds, and identity must not be null");
        }
        if (expiresAt.isBefore(notBefore) || notBefore.isBefore(issuedAt)) {
            throw new IllegalArgumentException("token time bounds must be ordered");
        }
        final Entry entry = new Entry(
                SafeIdentifiers.require(tenantId, "tenantId"),
                SafeIdentifiers.require(connectionId, "connectionId"),
                requireText(issuer, "issuer"),
                requireText(audience, "audience"),
                SafeIdentifiers.require(algorithm, "algorithm"),
                SafeIdentifiers.require(keyId, "keyId"),
                SafeIdentifiers.require(tokenType, "tokenType"),
                issuedAt,
                notBefore,
                expiresAt,
                signatureValid,
                identity);
        entries.put(fingerprintKey(token), entry);
        return this;
    }

    /**
     * Adds one active verification key within a tenant/connection scope.
     *
     * @param tenantId tenant scope
     * @param connectionId connection scope
     * @param keyId verification-key identifier
     * @return this validator
     */
    public InMemoryIdentityValidator activateKey(
            final String tenantId, final String connectionId, final String keyId)
    {
        final String scope = scope(tenantId, connectionId);
        activeKeys.compute(scope, (ignored, current) -> {
            final Set<String> updated = new LinkedHashSet<>(
                    current == null ? Collections.emptySet() : current);
            updated.add(SafeIdentifiers.require(keyId, "keyId"));
            return Collections.unmodifiableSet(updated);
        });
        return this;
    }

    /**
     * Atomically replaces the active key set, simulating rotation/cache invalidation.
     *
     * @param tenantId tenant scope
     * @param connectionId connection scope
     * @param keyId sole active verification-key identifier
     * @return this validator
     */
    public InMemoryIdentityValidator replaceActiveKey(
            final String tenantId, final String connectionId, final String keyId)
    {
        activeKeys.put(scope(tenantId, connectionId),
                Collections.singleton(SafeIdentifiers.require(keyId, "keyId")));
        return this;
    }

    public long getValidationCount() {
        return validationCount.get();
    }

    @Override
    public Mono<ValidatedIdentity> validate(final IdentityToken token, final IdentityPolicy policy) {
        if (token == null || policy == null) {
            return Mono.error(IdentityValidationException.forReason(
                    IdentityValidationFailureReason.POLICY_MISMATCH));
        }
        return Mono.defer(() -> Mono.fromSupplier(() -> validateNow(token, policy)));
    }

    private ValidatedIdentity validateNow(final IdentityToken token, final IdentityPolicy policy) {
        validationCount.incrementAndGet();
        final Entry entry = entries.get(fingerprintKey(token));
        if (entry == null) {
            throw failure(IdentityValidationFailureReason.UNKNOWN_TOKEN);
        }
        if (!entry.tenantId.equals(policy.getTenantId()) ||
                !entry.connectionId.equals(policy.getConnectionId()))
        {
            throw failure(IdentityValidationFailureReason.POLICY_MISMATCH);
        }
        if (!entry.signatureValid) {
            throw failure(IdentityValidationFailureReason.INVALID_SIGNATURE);
        }
        if (!entry.issuer.equals(policy.getIssuer())) {
            throw failure(IdentityValidationFailureReason.INVALID_ISSUER);
        }
        if (!entry.audience.equals(policy.getAudience())) {
            throw failure(IdentityValidationFailureReason.INVALID_AUDIENCE);
        }
        if (!policy.getAllowedAlgorithms().contains(entry.algorithm)) {
            throw failure(IdentityValidationFailureReason.DISALLOWED_ALGORITHM);
        }
        if (!entry.tokenType.equals(policy.getTokenType())) {
            throw failure(IdentityValidationFailureReason.INVALID_TOKEN_TYPE);
        }
        final Set<String> keys = activeKeys.getOrDefault(
                scope(entry.tenantId, entry.connectionId), Collections.emptySet());
        if (!keys.contains(entry.keyId)) {
            throw failure(IdentityValidationFailureReason.KEY_UNAVAILABLE);
        }
        final Instant now = clock.instant();
        if (now.plus(policy.getClockSkew()).isBefore(entry.notBefore) ||
                now.plus(policy.getClockSkew()).isBefore(entry.issuedAt))
        {
            throw failure(IdentityValidationFailureReason.TOKEN_NOT_YET_VALID);
        }
        if (now.minus(policy.getClockSkew()).isAfter(entry.expiresAt) ||
                now.minus(policy.getClockSkew()).isAfter(entry.issuedAt.plus(policy.getMaxTokenAge())))
        {
            throw failure(IdentityValidationFailureReason.TOKEN_EXPIRED);
        }
        if (!policy.getAllowedClaims().containsAll(entry.identity.getClaims().keySet())) {
            throw failure(IdentityValidationFailureReason.CLAIM_REJECTED);
        }
        return entry.identity;
    }

    private static IdentityValidationException failure(final IdentityValidationFailureReason reason) {
        return IdentityValidationException.forReason(reason);
    }

    private static String fingerprintKey(final IdentityToken token) {
        final StringBuilder result = new StringBuilder();
        for (byte value : token.fingerprint()) {
            result.append(String.format("%02x", value & BYTE_MASK));
        }
        return result.toString();
    }

    private static String scope(final String tenantId, final String connectionId) {
        return SafeIdentifiers.require(tenantId, "tenantId") + ':' +
                SafeIdentifiers.require(connectionId, "connectionId");
    }

    private static String requireText(final String value, final String argumentName) {
        if (value == null || value.isBlank() || value.length() > MAX_TEXT_LENGTH ||
                value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException(argumentName + " must be non-blank, bounded, and safe");
        }
        return value;
    }

    private static final class Entry {
        private final String tenantId;
        private final String connectionId;
        private final String issuer;
        private final String audience;
        private final String algorithm;
        private final String keyId;
        private final String tokenType;
        private final Instant issuedAt;
        private final Instant notBefore;
        private final Instant expiresAt;
        private final boolean signatureValid;
        private final ValidatedIdentity identity;

        private Entry(
                final String tenantId,
                final String connectionId,
                final String issuer,
                final String audience,
                final String algorithm,
                final String keyId,
                final String tokenType,
                final Instant issuedAt,
                final Instant notBefore,
                final Instant expiresAt,
                final boolean signatureValid,
                final ValidatedIdentity identity)
        {
            this.tenantId = tenantId;
            this.connectionId = connectionId;
            this.issuer = issuer;
            this.audience = audience;
            this.algorithm = algorithm;
            this.keyId = keyId;
            this.tokenType = tokenType;
            this.issuedAt = issuedAt;
            this.notBefore = notBefore;
            this.expiresAt = expiresAt;
            this.signatureValid = signatureValid;
            this.identity = identity;
        }
    }
}
