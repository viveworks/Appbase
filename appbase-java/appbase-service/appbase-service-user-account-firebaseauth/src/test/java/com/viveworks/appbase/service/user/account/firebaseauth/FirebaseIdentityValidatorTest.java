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
import com.google.api.core.ApiFutures;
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
import com.viveworks.appbase.client.cloud.identity.testkit.IdentityValidatorContractTest;
import com.viveworks.appbase.client.service.firebase.auth.FirebaseAuthClientIntegrationService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

class FirebaseIdentityValidatorTest extends IdentityValidatorContractTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String TENANT = "tenant";
    private static final String CONNECTION = "firebase";
    private static final String ISSUER = "https://securetoken.google.com/project";
    private static final String AUDIENCE = "project";
    private static final String SUCCESS_BEARER = "firebase-success-bearer";
    private static final URI FIREBASE_JWKS = URI.create(
            "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com");
    private static final Duration FIREBASE_CACHE_BOUND = Duration.ofHours(1);
    private static final Duration FIREBASE_ROTATION_GRACE = Duration.ofMinutes(5);

    private final AtomicLong workStarts = new AtomicLong();
    private final Map<String, ApiFuture<FirebaseToken>> futures = new LinkedHashMap<>();
    private final Map<IdentityValidationFailureReason, IdentityToken> failures =
            new EnumMap<>(IdentityValidationFailureReason.class);

    private FirebaseAuth firebaseAuth;
    private FirebaseIdentityValidator validator;
    private IdentityPolicy policy;
    private IdentityToken success;
    private ValidatedIdentity expected;

    @BeforeEach
    void setUp() {
        workStarts.set(0);
        futures.clear();
        failures.clear();

        firebaseAuth = Mockito.mock(FirebaseAuth.class);
        Mockito.when(firebaseAuth.verifyIdTokenAsync(Mockito.anyString(), Mockito.eq(true)))
                .thenAnswer(invocation -> {
                    workStarts.incrementAndGet();
                    return futures.get(invocation.getArgument(0, String.class));
                });
        final FirebaseAuthClientIntegrationService integrationService =
                Mockito.mock(FirebaseAuthClientIntegrationService.class);
        Mockito.when(integrationService.getClient()).thenReturn(firebaseAuth);

        validator = new FirebaseIdentityValidator(
                TENANT, CONNECTION, integrationService, Clock.fixed(NOW, ZoneOffset.UTC));
        policy = policy(TENANT, CONNECTION, Set.of("role"));
        success = new IdentityToken(SUCCESS_BEARER);
        expected = new ValidatedIdentity("subject", Map.of("role", "reader"));
        futures.put(SUCCESS_BEARER, immediateToken(TENANT, ISSUER, Map.of("role", "reader")));
        configureFailureFixtures();
    }

    @Override
    protected IdentityValidator validator() {
        return validator;
    }

    @Override
    protected IdentityPolicy policy() {
        return policy;
    }

    private static IdentityPolicy policy(
            final String tenantId, final String connectionId, final Set<String> allowedClaims)
    {
        return policy(tenantId, connectionId, Set.of("RS256"), "JWT", FIREBASE_JWKS,
                FIREBASE_CACHE_BOUND, FIREBASE_ROTATION_GRACE, allowedClaims);
    }

    private static IdentityPolicy policy(
            final String tenantId,
            final String connectionId,
            final Set<String> algorithms,
            final String tokenType,
            final URI jwksUri,
            final Duration cacheBound,
            final Duration rotationGrace,
            final Set<String> allowedClaims)
    {
        return new IdentityPolicy(
                tenantId,
                connectionId,
                ISSUER,
                AUDIENCE,
                algorithms,
                jwksUri,
                cacheBound,
                rotationGrace,
                tokenType,
                Duration.ofSeconds(30),
                Duration.ofHours(1),
                allowedClaims);
    }

    @Override
    protected IdentityPolicy policyForFailure(final IdentityValidationFailureReason reason) {
        if (reason == IdentityValidationFailureReason.DISALLOWED_ALGORITHM) {
            return policy(TENANT, CONNECTION, Set.of("ES256"), "JWT", FIREBASE_JWKS,
                    FIREBASE_CACHE_BOUND, FIREBASE_ROTATION_GRACE, Set.of("role"));
        }
        if (reason == IdentityValidationFailureReason.INVALID_TOKEN_TYPE) {
            return policy(TENANT, CONNECTION, Set.of("RS256"), "OPAQUE", FIREBASE_JWKS,
                    FIREBASE_CACHE_BOUND, FIREBASE_ROTATION_GRACE, Set.of("role"));
        }
        if (reason == IdentityValidationFailureReason.POLICY_MISMATCH) {
            return policy("other-tenant", CONNECTION, Set.of("role"));
        }
        return policy;
    }

    @Override
    protected IdentityToken successfulToken() {
        return success;
    }

    @Override
    protected ValidatedIdentity expectedIdentity() {
        return expected;
    }

    @Override
    protected IdentityToken tokenFailingWith(final IdentityValidationFailureReason reason) {
        return failures.get(reason);
    }

    @Override
    protected long workStartCount() {
        return workStarts.get();
    }

    @Test
    void alwaysChecksRevocationAndMapsRevokedTokens() {
        final String bearer = failureBearer(IdentityValidationFailureReason.UNKNOWN_TOKEN);

        StepVerifier.create(validator.validate(failures.get(IdentityValidationFailureReason.UNKNOWN_TOKEN), policy))
                .expectErrorMatches(error -> hasReason(error, IdentityValidationFailureReason.UNKNOWN_TOKEN))
                .verify();

        Mockito.verify(firebaseAuth).verifyIdTokenAsync(bearer, true);
    }

    @Test
    void acceptsOnlyExactDecodedTenant() {
        final String nullTenantBearer = "firebase-null-tenant";
        final String wrongTenantBearer = "firebase-wrong-tenant";
        futures.put(nullTenantBearer, immediateToken(null, ISSUER, Map.of("role", "reader")));
        futures.put(wrongTenantBearer, immediateToken("other-tenant", ISSUER, Map.of("role", "reader")));

        StepVerifier.create(validator.validate(new IdentityToken(nullTenantBearer), policy))
                .expectErrorMatches(error -> hasReason(error, IdentityValidationFailureReason.POLICY_MISMATCH))
                .verify();
        StepVerifier.create(validator.validate(new IdentityToken(wrongTenantBearer), policy))
                .expectErrorMatches(error -> hasReason(error, IdentityValidationFailureReason.POLICY_MISMATCH))
                .verify();
        StepVerifier.create(validator.validate(success, policy))
                .expectNext(expected)
                .verifyComplete();
    }

    @Test
    void rejectsUnsupportedFirebaseKeyPolicyBeforeProviderWork() {
        final long before = workStarts.get();
        final IdentityPolicy wrongUri = policy(TENANT, CONNECTION, Set.of("RS256"), "JWT",
                URI.create("https://example.test/keys"), FIREBASE_CACHE_BOUND,
                FIREBASE_ROTATION_GRACE, Set.of("role"));
        final IdentityPolicy wrongCacheBound = policy(TENANT, CONNECTION, Set.of("RS256"), "JWT",
                FIREBASE_JWKS, FIREBASE_CACHE_BOUND.plusSeconds(1),
                FIREBASE_ROTATION_GRACE, Set.of("role"));
        final IdentityPolicy wrongRotationGrace = policy(TENANT, CONNECTION, Set.of("RS256"), "JWT",
                FIREBASE_JWKS, FIREBASE_CACHE_BOUND,
                FIREBASE_ROTATION_GRACE.plusSeconds(1), Set.of("role"));

        assertPolicyMismatch(wrongUri);
        assertPolicyMismatch(wrongCacheBound);
        assertPolicyMismatch(wrongRotationGrace);
        Assertions.assertEquals(before, workStarts.get());
    }

    @Test
    void providerFailureIsSanitizedAndMapped() {
        final String bearer = "firebase-provider-secret-bearer";
        final FirebaseAuthException providerFailure = Mockito.mock(FirebaseAuthException.class);
        Mockito.when(providerFailure.getAuthErrorCode()).thenReturn(AuthErrorCode.INVALID_ID_TOKEN);
        futures.put(bearer, ApiFutures.immediateFailedFuture(providerFailure));

        StepVerifier.create(validator.validate(new IdentityToken(bearer), policy))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.INVALID_SIGNATURE &&
                        !error.getMessage().contains(bearer) &&
                        !error.getMessage().contains(providerFailure.toString()))
                .verify();
    }

    @Test
    void cancellationAfterDemandCancelsTheSdkFuture() {
        final String bearer = "firebase-active-bearer";
        @SuppressWarnings("unchecked")
        final ApiFuture<FirebaseToken> active = Mockito.mock(ApiFuture.class);
        futures.put(bearer, active);
        final long before = workStarts.get();

        StepVerifier.create(validator.validate(new IdentityToken(bearer), policy))
                .then(() -> Assertions.assertEquals(before + 1, workStarts.get()))
                .thenCancel()
                .verify();

        Mockito.verify(active).cancel(false);
    }

    @Test
    void rejectsWrongScopeBeforeStartingFirebaseWork() {
        final IdentityPolicy wrongScope = policy("other-tenant", CONNECTION, Set.of("role"));
        final long before = workStarts.get();

        StepVerifier.create(validator.validate(success, wrongScope))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.POLICY_MISMATCH)
                .verify();

        Assertions.assertEquals(before, workStarts.get());
    }

    @Test
    void rejectsStructuredAllowedClaim() {
        final String bearer = "firebase-structured-claim";
        futures.put(bearer, immediateToken(TENANT, ISSUER, Map.of("role", Map.of("nested", "value"))));

        StepVerifier.create(validator.validate(new IdentityToken(bearer), policy))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.CLAIM_REJECTED)
                .verify();
    }

    @Test
    void rejectsTokenOlderThanPolicyEvenWhenExpirationIsFuture() {
        final String bearer = "firebase-over-age-token";
        futures.put(bearer, immediateToken(TENANT, ISSUER, Map.of(
                "iat", NOW.minus(Duration.ofHours(2)).getEpochSecond(),
                "exp", NOW.plusSeconds(600).getEpochSecond(),
                "role", "reader")));

        StepVerifier.create(validator.validate(new IdentityToken(bearer), policy))
                .expectErrorMatches(error -> hasReason(error, IdentityValidationFailureReason.TOKEN_EXPIRED))
                .verify();
    }

    private void configureFailureFixtures() {
        putFailure(IdentityValidationFailureReason.UNKNOWN_TOKEN,
                failedProvider(AuthErrorCode.REVOKED_ID_TOKEN));
        putFailure(IdentityValidationFailureReason.INVALID_SIGNATURE,
                failedProvider(AuthErrorCode.INVALID_ID_TOKEN));
        putFailure(IdentityValidationFailureReason.INVALID_ISSUER,
                immediateToken(TENANT, "https://securetoken.google.com/other", Map.of("role", "reader")));
        putFailure(IdentityValidationFailureReason.INVALID_AUDIENCE,
                immediateToken(TENANT, ISSUER, Map.of("aud", "other-project", "role", "reader")));
        putFailure(IdentityValidationFailureReason.DISALLOWED_ALGORITHM,
                immediateToken(TENANT, ISSUER, Map.of("role", "reader")));
        putFailure(IdentityValidationFailureReason.INVALID_TOKEN_TYPE,
                immediateToken(TENANT, ISSUER, Map.of("role", "reader")));
        putFailure(IdentityValidationFailureReason.KEY_UNAVAILABLE,
                failedProvider(AuthErrorCode.CERTIFICATE_FETCH_FAILED));
        putFailure(IdentityValidationFailureReason.TOKEN_NOT_YET_VALID,
                immediateToken(TENANT, ISSUER, Map.of(
                        "nbf", NOW.plusSeconds(120).getEpochSecond(), "role", "reader")));
        putFailure(IdentityValidationFailureReason.TOKEN_EXPIRED,
                immediateToken(TENANT, ISSUER, Map.of(
                        "exp", NOW.minusSeconds(120).getEpochSecond(),
                        "role", "reader")));
        putFailure(IdentityValidationFailureReason.CLAIM_REJECTED,
                immediateToken(TENANT, ISSUER, Map.of("iat", "not-a-timestamp", "role", "reader")));
        putFailure(IdentityValidationFailureReason.POLICY_MISMATCH,
                immediateToken(TENANT, ISSUER, Map.of("role", "reader")));
    }

    private void putFailure(
            final IdentityValidationFailureReason reason, final ApiFuture<FirebaseToken> future)
    {
        final String bearer = failureBearer(reason);
        failures.put(reason, new IdentityToken(bearer));
        futures.put(bearer, future);
    }

    private void assertPolicyMismatch(final IdentityPolicy candidate) {
        StepVerifier.create(validator.validate(success, candidate))
                .expectErrorMatches(error -> hasReason(error, IdentityValidationFailureReason.POLICY_MISMATCH))
                .verify();
    }

    private static String failureBearer(final IdentityValidationFailureReason reason) {
        return "firebase-failure-" + reason.name();
    }

    private static boolean hasReason(
            final Throwable error, final IdentityValidationFailureReason reason)
    {
        return error instanceof IdentityValidationException &&
                ((IdentityValidationException) error).getReason() == reason;
    }

    private static ApiFuture<FirebaseToken> failedProvider(final AuthErrorCode code) {
        final FirebaseAuthException failure = Mockito.mock(FirebaseAuthException.class);
        Mockito.when(failure.getAuthErrorCode()).thenReturn(code);
        return ApiFutures.immediateFailedFuture(failure);
    }

    private static ApiFuture<FirebaseToken> immediateToken(
            final String tenantId, final String issuer, final Map<String, Object> claimOverrides)
    {
        return ApiFutures.immediateFuture(firebaseToken(tenantId, issuer, claimOverrides));
    }

    private static FirebaseToken firebaseToken(final Map<String, Object> projectedClaims) {
        return firebaseToken(TENANT, ISSUER, projectedClaims);
    }

    private static FirebaseToken firebaseToken(
            final String tenantId, final String issuer, final Map<String, Object> claimOverrides)
    {
        final FirebaseToken token = Mockito.mock(FirebaseToken.class);
        final Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("aud", AUDIENCE);
        claims.put("iat", NOW.minusSeconds(60).getEpochSecond());
        claims.put("exp", NOW.plusSeconds(600).getEpochSecond());
        claims.put("unrequested", "must-not-project");
        claims.putAll(claimOverrides);
        Mockito.when(token.getUid()).thenReturn("subject");
        Mockito.when(token.getTenantId()).thenReturn(tenantId);
        Mockito.when(token.getIssuer()).thenReturn(issuer);
        Mockito.when(token.getClaims()).thenReturn(claims);
        return token;
    }

}
