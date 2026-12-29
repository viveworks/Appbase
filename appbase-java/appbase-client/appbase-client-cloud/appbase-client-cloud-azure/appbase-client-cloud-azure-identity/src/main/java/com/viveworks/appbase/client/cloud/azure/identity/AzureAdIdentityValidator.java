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

package com.viveworks.appbase.client.cloud.azure.identity;

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationException;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationFailureReason;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksTokenVerifier;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationException;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationPolicy;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerifiedToken;
import com.viveworks.appbase.client.cloud.identity.jwks.NimbusJwksVerifier;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Tenant-bound Microsoft Entra v2 access-token adapter backed by the shared Nimbus JWKS engine.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AzureAdIdentityValidator implements IdentityValidator {

    private static final int MAX_SCOPE_LENGTH = 2048;
    private static final int MAX_DIRECTORY_TENANT_LENGTH = 253;
    private static final String ACCESS_TOKEN = "access";
    private static final java.util.Set<String> ALGORITHMS = java.util.Set.of("RS256");
    private static final String AUTHORITY = "https://login.microsoftonline.com/";

    private final String tenantId;
    private final String connectionId;
    private final String directoryTenantId;
    private final String signInClientId;
    private final String resourceAudience;
    private final Function<IdentityPolicy, JwksTokenVerifier> verifierFactory;
    private final Map<VerifierKey, JwksTokenVerifier> verifiers = new ConcurrentHashMap<>();

    /**
     * Creates an Entra access-token adapter for one exact Appbase scope and resource.
     *
     * @param tenantId exact tenant scope
     * @param connectionId exact connection scope
     * @param directoryTenantId exact Entra directory GUID or verified domain
     * @param signInClientId client ID of the sign-in application receiving ID tokens
     * @param resourceAudience exact audience of the protected API access tokens
     */
    public AzureAdIdentityValidator(
            final String tenantId, final String connectionId, final String directoryTenantId,
            final String signInClientId, final String resourceAudience)
    {
        this(tenantId, connectionId, directoryTenantId, signInClientId, resourceAudience,
                policy -> new NimbusJwksVerifier(sharedPolicy(policy)));
    }

    AzureAdIdentityValidator(
            final String tenantId,
            final String connectionId,
            final String directoryTenantId,
            final String signInClientId,
            final String resourceAudience,
            final Function<IdentityPolicy, JwksTokenVerifier> verifierFactory)
    {
        this.tenantId = requireScope(tenantId, "tenantId");
        this.connectionId = requireScope(connectionId, "connectionId");
        this.directoryTenantId = requireDirectoryTenant(directoryTenantId);
        this.signInClientId = requireScope(signInClientId, "signInClientId");
        this.resourceAudience = requireScope(resourceAudience, "resourceAudience");
        if (sameClientId(this.signInClientId, this.resourceAudience)) {
            throw new IllegalArgumentException("resourceAudience must differ from signInClientId");
        }
        this.verifierFactory = Objects.requireNonNull(verifierFactory, "verifierFactory");
    }

    @Override
    public Mono<ValidatedIdentity> validate(final IdentityToken token, final IdentityPolicy policy) {
        if (token == null || policy == null) {
            return Mono.error(failure(IdentityValidationFailureReason.POLICY_MISMATCH));
        }
        try {
            requirePolicy(policy);
        } catch (IdentityValidationException exception) {
            return Mono.error(exception);
        }
        return onDemand(token, policy);
    }

    private Mono<ValidatedIdentity> onDemand(final IdentityToken token, final IdentityPolicy policy) {
        return Mono.create(sink -> {
            final AtomicBoolean started = new AtomicBoolean();
            final AtomicBoolean cancelled = new AtomicBoolean();
            final AtomicReference<Disposable> task = new AtomicReference<>();
            sink.onCancel(() -> {
                cancelled.set(true);
                final Disposable active = task.get();
                if (active != null) {
                    active.dispose();
                }
            });
            sink.onRequest(ignored -> {
                if (!started.compareAndSet(false, true) || cancelled.get()) {
                    return;
                }
                task.set(Schedulers.boundedElastic().schedule(() -> verify(token, policy, cancelled, sink)));
            });
        });
    }

    private void verify(
            final IdentityToken token,
            final IdentityPolicy policy,
            final AtomicBoolean cancelled,
            final reactor.core.publisher.MonoSink<ValidatedIdentity> sink)
    {
        try {
            final JwksTokenVerifier verifier = verifiers.computeIfAbsent(
                    VerifierKey.from(policy), ignored -> verifierFactory.apply(policy));
            final JwksVerifiedToken verified = token.useBearer(verifier::verify);
            if (!cancelled.get()) {
                if (!List.of(resourceAudience).equals(verified.audience())) {
                    throw failure(IdentityValidationFailureReason.INVALID_AUDIENCE);
                }
                sink.success(project(verified, policy));
            }
        } catch (JwksVerificationException exception) {
            sink.error(failure(mapReason(exception)));
        } catch (IdentityValidationException exception) {
            sink.error(exception);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            sink.error(failure(IdentityValidationFailureReason.KEY_UNAVAILABLE));
        }
    }

    private void requirePolicy(final IdentityPolicy policy) {
        if (!tenantId.equals(policy.getTenantId()) || !connectionId.equals(policy.getConnectionId())) {
            throw failure(IdentityValidationFailureReason.POLICY_MISMATCH);
        }
        if (!ACCESS_TOKEN.equals(policy.getTokenType())) {
            throw failure(IdentityValidationFailureReason.INVALID_TOKEN_TYPE);
        }
        if (!resourceAudience.equals(policy.getAudience()) ||
                sameClientId(signInClientId, policy.getAudience()))
        {
            throw failure(IdentityValidationFailureReason.INVALID_AUDIENCE);
        }
        if (!ALGORITHMS.equals(policy.getAllowedAlgorithms())) {
            throw failure(IdentityValidationFailureReason.DISALLOWED_ALGORITHM);
        }
        final String expectedIssuer = AUTHORITY + directoryTenantId + "/v2.0";
        if (!expectedIssuer.equals(policy.getIssuer())) {
            throw failure(IdentityValidationFailureReason.INVALID_ISSUER);
        }
        final URI expectedKeys = URI.create(
                AUTHORITY + directoryTenantId + "/discovery/v2.0/keys");
        if (!expectedKeys.equals(policy.getJwksUri())) {
            throw failure(IdentityValidationFailureReason.POLICY_MISMATCH);
        }
    }

    static JwksVerificationPolicy sharedPolicy(final IdentityPolicy policy) {
        return new JwksVerificationPolicy(
                policy.getJwksUri(),
                policy.getIssuer(),
                "aud",
                policy.getAudience(),
                policy.getAllowedAlgorithms(),
                "ver",
                "2.0",
                policy.getJwksCacheTtl(),
                policy.getKeyRotationGrace(),
                policy.getClockSkew(),
                policy.getMaxTokenAge());
    }

    private static ValidatedIdentity project(
            final JwksVerifiedToken verified, final IdentityPolicy policy)
    {
        final Map<String, String> projected = new LinkedHashMap<>();
        for (final String name : policy.getAllowedClaims()) {
            final Object value = verified.claims().get(name);
            if (value != null) {
                if (!(value instanceof String)) {
                    throw failure(IdentityValidationFailureReason.CLAIM_REJECTED);
                }
                projected.put(name, (String) value);
            }
        }
        try {
            return new ValidatedIdentity(verified.subject(), projected);
        } catch (IllegalArgumentException exception) {
            throw failure(IdentityValidationFailureReason.CLAIM_REJECTED);
        }
    }

    private static IdentityValidationFailureReason mapReason(final JwksVerificationException failure) {
        return switch (failure.getReason()) {
            case MALFORMED -> IdentityValidationFailureReason.UNKNOWN_TOKEN;
            case INVALID_SIGNATURE -> IdentityValidationFailureReason.INVALID_SIGNATURE;
            case INVALID_ISSUER -> IdentityValidationFailureReason.INVALID_ISSUER;
            case INVALID_AUDIENCE -> IdentityValidationFailureReason.INVALID_AUDIENCE;
            case DISALLOWED_ALGORITHM -> IdentityValidationFailureReason.DISALLOWED_ALGORITHM;
            case INVALID_TOKEN_TYPE -> IdentityValidationFailureReason.INVALID_TOKEN_TYPE;
            case KEY_UNAVAILABLE -> IdentityValidationFailureReason.KEY_UNAVAILABLE;
            case TOKEN_NOT_YET_VALID -> IdentityValidationFailureReason.TOKEN_NOT_YET_VALID;
            case TOKEN_EXPIRED -> IdentityValidationFailureReason.TOKEN_EXPIRED;
            case CLAIM_REJECTED -> IdentityValidationFailureReason.CLAIM_REJECTED;
        };
    }

    private static String requireScope(final String value, final String name) {
        if (value == null || value.isBlank() || value.length() > MAX_SCOPE_LENGTH ||
                value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException(name + " must be bounded non-control text");
        }
        return value;
    }

    private static String requireDirectoryTenant(final String value) {
        if (value == null || value.length() > MAX_DIRECTORY_TENANT_LENGTH ||
                !value.matches("[A-Za-z0-9]+(?:[.-][A-Za-z0-9]+)*") ||
                "common".equalsIgnoreCase(value) || "organizations".equalsIgnoreCase(value) ||
                "consumers".equalsIgnoreCase(value))
        {
            throw new IllegalArgumentException("directoryTenantId must be one exact directory tenant");
        }
        return value;
    }

    private static boolean sameClientId(final String left, final String right) {
        try {
            return UUID.fromString(left).equals(UUID.fromString(right));
        } catch (IllegalArgumentException exception) {
            return left.equalsIgnoreCase(right);
        }
    }

    private static IdentityValidationException failure(final IdentityValidationFailureReason reason) {
        return IdentityValidationException.forReason(reason);
    }

    private record VerifierKey(
            URI jwksUri,
            String issuer,
            String audience,
            java.util.Set<String> algorithms,
            String tokenType,
            java.time.Duration cacheTtl,
            java.time.Duration rotationGrace,
            java.time.Duration clockSkew,
            java.time.Duration maxTokenAge)
    {

        private static VerifierKey from(final IdentityPolicy policy) {
            return new VerifierKey(
                    policy.getJwksUri(),
                    policy.getIssuer(),
                    policy.getAudience(),
                    policy.getAllowedAlgorithms(),
                    policy.getTokenType(),
                    policy.getJwksCacheTtl(),
                    policy.getKeyRotationGrace(),
                    policy.getClockSkew(),
                    policy.getMaxTokenAge());
        }
    }
}
