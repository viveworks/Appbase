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
            "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");

    private final AtomicLong workStarts = new AtomicLong();
    private final Map<String, ApiFuture<FirebaseToken>> futures = new LinkedHashMap<>();
    private final Map<IdentityValidationFailureReason, IdentityToken> failures =
            new EnumMap<>(IdentityValidationFailureReason.class);

    private FirebaseIdentityValidator validator;
    private IdentityPolicy policy;
    private IdentityToken success;
    private ValidatedIdentity expected;

    @BeforeEach
    void setUp() {
        workStarts.set(0);
        futures.clear();
        failures.clear();

        final FirebaseAuth firebaseAuth = Mockito.mock(FirebaseAuth.class);
        Mockito.when(firebaseAuth.verifyIdTokenAsync(Mockito.anyString(), Mockito.eq(true)))
                .thenAnswer(invocation -> {
                    workStarts.incrementAndGet();
                    return futures.get(invocation.getArgument(0, String.class));
                });
        final FirebaseAuthClientIntegrationService integrationService =
                Mockito.mock(FirebaseAuthClientIntegrationService.class);
        Mockito.when(integrationService.getClient()).thenReturn(firebaseAuth);

        validator = new FirebaseIdentityValidator(
                TENANT, CONNECTION, integrationService, true, Clock.fixed(NOW, ZoneOffset.UTC));
        policy = policy(TENANT, CONNECTION, Set.of("role"));
        success = new IdentityToken(SUCCESS_BEARER);
        expected = new ValidatedIdentity("subject", Map.of("role", "reader"));
        futures.put(SUCCESS_BEARER, ApiFutures.immediateFuture(firebaseToken(Map.of("role", "reader"))));

        for (IdentityValidationFailureReason reason : IdentityValidationFailureReason.values()) {
            final String bearer = "firebase-failure-" + reason.name();
            failures.put(reason, new IdentityToken(bearer));
            futures.put(bearer, ApiFutures.immediateFailedFuture(IdentityValidationException.forReason(reason)));
        }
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
        return new IdentityPolicy(
                tenantId,
                connectionId,
                ISSUER,
                AUDIENCE,
                Set.of("RS256"),
                FIREBASE_JWKS,
                Duration.ofHours(1),
                Duration.ofMinutes(5),
                "JWT",
                Duration.ofSeconds(30),
                Duration.ofHours(1),
                allowedClaims);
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
        futures.put(bearer, ApiFutures.immediateFuture(firebaseToken(Map.of("role", Map.of("nested", "value")))));

        StepVerifier.create(validator.validate(new IdentityToken(bearer), policy))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.CLAIM_REJECTED)
                .verify();
    }

    private static FirebaseToken firebaseToken(final Map<String, Object> projectedClaims) {
        final FirebaseToken token = Mockito.mock(FirebaseToken.class);
        final Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("aud", AUDIENCE);
        claims.put("iat", NOW.minusSeconds(60).getEpochSecond());
        claims.put("exp", NOW.plusSeconds(600).getEpochSecond());
        claims.put("unrequested", "must-not-project");
        claims.putAll(projectedClaims);
        Mockito.when(token.getUid()).thenReturn("subject");
        Mockito.when(token.getTenantId()).thenReturn(TENANT);
        Mockito.when(token.getIssuer()).thenReturn(ISSUER);
        Mockito.when(token.getClaims()).thenReturn(claims);
        return token;
    }

}
