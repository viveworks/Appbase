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

package com.viveworks.appbase.service.user.account.firebaseauth;

import com.google.api.core.ApiFuture;
import com.google.api.core.ApiFutureCallback;
import com.google.api.core.ApiFutures;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationException;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationFailureReason;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import com.viveworks.appbase.client.service.firebase.auth.FirebaseAuthClientIntegrationService;
import reactor.core.publisher.Mono;
import reactor.core.publisher.MonoSink;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Adapts the existing Firebase Admin SDK verifier to the provider-neutral identity contract.
 * Policies must select Firebase's canonical Secure Token public-key endpoint and this adapter's
 * fixed one-hour cache and five-minute rotation compatibility bounds. Firebase Admin remains the
 * sole verifier and governs actual key refresh from the endpoint's cache-control response.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class FirebaseIdentityValidator implements IdentityValidator {

    private static final int MAX_SCOPE_LENGTH = 2048;
    private static final String FIREBASE_ALGORITHM = "RS256";
    private static final String FIREBASE_TOKEN_TYPE = "JWT";
    private static final URI FIREBASE_PUBLIC_KEYS_URI = URI.create(
            "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com");
    private static final Duration FIREBASE_CACHE_COMPATIBILITY_BOUND = Duration.ofHours(1);
    private static final Duration FIREBASE_ROTATION_COMPATIBILITY_GRACE = Duration.ofMinutes(5);

    private final String tenantId;
    private final String connectionId;
    private final FirebaseAuthClientIntegrationService integrationService;
    private final Clock clock;

    /**
     * Creates an adapter around the existing Firebase client integration.
     *
     * @param tenantId exact Appbase tenant scope
     * @param connectionId exact Appbase connection scope
     * @param integrationService existing Firebase Auth client integration
     */
    public FirebaseIdentityValidator(
            final String tenantId,
            final String connectionId,
            final FirebaseAuthClientIntegrationService integrationService)
    {
        this(tenantId, connectionId, integrationService, Clock.systemUTC());
    }

    FirebaseIdentityValidator(
            final String tenantId,
            final String connectionId,
            final FirebaseAuthClientIntegrationService integrationService,
            final Clock clock)
    {
        this.tenantId = requireScope(tenantId, "tenantId");
        this.connectionId = requireScope(connectionId, "connectionId");
        this.integrationService = Objects.requireNonNull(integrationService, "integrationService");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public Mono<ValidatedIdentity> validate(final IdentityToken token, final IdentityPolicy policy) {
        if (token == null || policy == null) {
            return Mono.error(failure(IdentityValidationFailureReason.POLICY_MISMATCH));
        }
        return verifyOnDemand(token, policy)
                .map(decoded -> validateDecoded(decoded, policy))
                .onErrorMap(
                        error -> !(error instanceof IdentityValidationException),
                        FirebaseIdentityValidator::mapFailure);
    }

    private Mono<FirebaseToken> verifyOnDemand(
            final IdentityToken token, final IdentityPolicy policy)
    {
        return Mono.create(sink -> {
            final AtomicBoolean started = new AtomicBoolean();
            final AtomicBoolean cancelled = new AtomicBoolean();
            final AtomicReference<ApiFuture<FirebaseToken>> activeFuture = new AtomicReference<>();
            sink.onCancel(() -> {
                cancelled.set(true);
                final ApiFuture<FirebaseToken> future = activeFuture.get();
                if (future != null) {
                    future.cancel(false);
                }
            });
            sink.onRequest(ignored -> {
                if (!started.compareAndSet(false, true) || cancelled.get()) {
                    return;
                }
                final ApiFuture<FirebaseToken> future;
                try {
                    future = beginVerification(token, policy);
                } catch (IdentityValidationException | IllegalArgumentException error) {
                    sink.error(error);
                    return;
                }
                if (future == null) {
                    sink.error(failure(IdentityValidationFailureReason.KEY_UNAVAILABLE));
                    return;
                }
                activeFuture.set(future);
                if (cancelled.get()) {
                    future.cancel(false);
                    return;
                }
                attachFuture(future, sink);
            });
        });
    }

    private ApiFuture<FirebaseToken> beginVerification(
            final IdentityToken token, final IdentityPolicy policy)
    {
        requirePolicy(policy);
        final FirebaseAuth firebaseAuth = integrationService.getClient();
        if (firebaseAuth == null) {
            throw failure(IdentityValidationFailureReason.KEY_UNAVAILABLE);
        }
        return token.useBearer(bearer -> firebaseAuth.verifyIdTokenAsync(bearer, true));
    }

    private void requirePolicy(final IdentityPolicy policy) {
        if (!tenantId.equals(policy.getTenantId()) || !connectionId.equals(policy.getConnectionId())) {
            throw failure(IdentityValidationFailureReason.POLICY_MISMATCH);
        }
        if (!policy.getAllowedAlgorithms().contains(FIREBASE_ALGORITHM)) {
            throw failure(IdentityValidationFailureReason.DISALLOWED_ALGORITHM);
        }
        if (!FIREBASE_TOKEN_TYPE.equals(policy.getTokenType())) {
            throw failure(IdentityValidationFailureReason.INVALID_TOKEN_TYPE);
        }
        if (!FIREBASE_PUBLIC_KEYS_URI.equals(policy.getJwksUri()) ||
                !FIREBASE_CACHE_COMPATIBILITY_BOUND.equals(policy.getJwksCacheTtl()) ||
                !FIREBASE_ROTATION_COMPATIBILITY_GRACE.equals(policy.getKeyRotationGrace()))
        {
            throw failure(IdentityValidationFailureReason.POLICY_MISMATCH);
        }
    }

    private ValidatedIdentity validateDecoded(
            final FirebaseToken decoded, final IdentityPolicy policy)
    {
        if (!policy.getIssuer().equals(decoded.getIssuer())) {
            throw failure(IdentityValidationFailureReason.INVALID_ISSUER);
        }
        if (!tenantId.equals(decoded.getTenantId())) {
            throw failure(IdentityValidationFailureReason.POLICY_MISMATCH);
        }

        final Map<String, Object> claims = decoded.getClaims();
        if (claims == null || !policy.getAudience().equals(claims.get("aud"))) {
            throw failure(IdentityValidationFailureReason.INVALID_AUDIENCE);
        }
        validateTime(claims, policy);

        final Map<String, String> projected = new LinkedHashMap<>();
        for (String claimName : policy.getAllowedClaims()) {
            final Object value = claims.get(claimName);
            if (value == null) {
                continue;
            }
            if (!(value instanceof String) && !(value instanceof Number) && !(value instanceof Boolean)) {
                throw failure(IdentityValidationFailureReason.CLAIM_REJECTED);
            }
            projected.put(claimName, String.valueOf(value));
        }
        return new ValidatedIdentity(decoded.getUid(), projected);
    }

    private void validateTime(final Map<String, Object> claims, final IdentityPolicy policy) {
        final Instant issuedAt = requiredInstant(claims, "iat");
        final Instant expiresAt = requiredInstant(claims, "exp");
        final Instant notBefore = optionalInstant(claims, "nbf");
        final Instant now = clock.instant();
        if (now.plus(policy.getClockSkew()).isBefore(issuedAt) ||
                (notBefore != null && now.plus(policy.getClockSkew()).isBefore(notBefore)))
        {
            throw failure(IdentityValidationFailureReason.TOKEN_NOT_YET_VALID);
        }
        if (now.minus(policy.getClockSkew()).isAfter(expiresAt) ||
                now.minus(policy.getClockSkew()).isAfter(issuedAt.plus(policy.getMaxTokenAge())))
        {
            throw failure(IdentityValidationFailureReason.TOKEN_EXPIRED);
        }
    }

    private static Instant requiredInstant(final Map<String, Object> claims, final String name) {
        final Instant value = optionalInstant(claims, name);
        if (value == null) {
            throw failure(IdentityValidationFailureReason.CLAIM_REJECTED);
        }
        return value;
    }

    private static Instant optionalInstant(final Map<String, Object> claims, final String name) {
        final Object value = claims.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number)) {
            throw failure(IdentityValidationFailureReason.CLAIM_REJECTED);
        }
        return Instant.ofEpochSecond(((Number) value).longValue());
    }

    private static void attachFuture(
            final ApiFuture<FirebaseToken> future, final MonoSink<FirebaseToken> sink)
    {
        ApiFutures.addCallback(future, new ApiFutureCallback<FirebaseToken>() {
            @Override
            public void onSuccess(final FirebaseToken value) {
                if (value == null) {
                    sink.error(failure(IdentityValidationFailureReason.UNKNOWN_TOKEN));
                } else {
                    sink.success(value);
                }
            }

            @Override
            public void onFailure(final Throwable error) {
                sink.error(error);
            }
        }, MoreExecutors.directExecutor());
    }

    private static Throwable mapFailure(final Throwable error) {
        if (error instanceof FirebaseAuthException) {
            final AuthErrorCode code = ((FirebaseAuthException) error).getAuthErrorCode();
            if (code == AuthErrorCode.EXPIRED_ID_TOKEN) {
                return failure(IdentityValidationFailureReason.TOKEN_EXPIRED);
            }
            if (code == AuthErrorCode.CERTIFICATE_FETCH_FAILED) {
                return failure(IdentityValidationFailureReason.KEY_UNAVAILABLE);
            }
            if (code == AuthErrorCode.TENANT_ID_MISMATCH || code == AuthErrorCode.TENANT_NOT_FOUND) {
                return failure(IdentityValidationFailureReason.POLICY_MISMATCH);
            }
            if (code == AuthErrorCode.REVOKED_ID_TOKEN || code == AuthErrorCode.USER_DISABLED ||
                    code == AuthErrorCode.USER_NOT_FOUND)
            {
                return failure(IdentityValidationFailureReason.UNKNOWN_TOKEN);
            }
            return failure(IdentityValidationFailureReason.INVALID_SIGNATURE);
        }
        if (error instanceof IllegalArgumentException) {
            return failure(IdentityValidationFailureReason.CLAIM_REJECTED);
        }
        return failure(IdentityValidationFailureReason.KEY_UNAVAILABLE);
    }

    private static IdentityValidationException failure(final IdentityValidationFailureReason reason) {
        return IdentityValidationException.forReason(reason);
    }

    private static String requireScope(final String value, final String name) {
        if (value == null || value.isBlank() || value.length() > MAX_SCOPE_LENGTH ||
                value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException(name + " must be non-blank, bounded, and safe");
        }
        return value;
    }
}
