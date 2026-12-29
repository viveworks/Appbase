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

package com.viveworks.appbase.client.cloud.aws.cognito;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationException;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationFailureReason;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerifiedToken;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

class CognitoIdentityValidatorTest {

    private static final String TENANT = "tenant";
    private static final String CONNECTION = "cognito";
    private static final String ISSUER = "https://cognito-idp.us-east-1.amazonaws.com/us-east-1_pool";

    @Test
    void projectsOnlyAllowedClaimsThroughTheSharedVerifier() {
        final AtomicInteger calls = new AtomicInteger();
        final CognitoIdentityValidator validator = new CognitoIdentityValidator(
                TENANT, CONNECTION, ignored -> bearer -> {
                    calls.incrementAndGet();
                    return verified();
                });

        StepVerifier.create(validator.validate(new IdentityToken("bearer"), policy("access", Set.of("role"))))
                .expectNext(new ValidatedIdentity("subject", Map.of("role", "reader")))
                .verifyComplete();

        assertEquals(1, calls.get());
    }

    @Test
    void cancellationBeforeDemandDoesNotInvokeTheSharedVerifier() {
        final AtomicInteger calls = new AtomicInteger();
        final CognitoIdentityValidator validator = new CognitoIdentityValidator(
                TENANT, CONNECTION, ignored -> bearer -> {
                    calls.incrementAndGet();
                    return verified();
                });

        StepVerifier.create(
                        validator.validate(new IdentityToken("bearer"), policy("id", Set.of("role"))), 0)
                .thenCancel()
                .verify();

        assertEquals(0, calls.get());
    }

    @Test
    void rejectsNonCanonicalCognitoKeyEndpointsBeforeVerification() {
        final IdentityPolicy wrongKeys = new IdentityPolicy(
                TENANT,
                CONNECTION,
                ISSUER,
                "client",
                Set.of("RS256"),
                URI.create("https://example.test/keys"),
                Duration.ofMinutes(10),
                Duration.ofMinutes(5),
                "access",
                Duration.ofSeconds(30),
                Duration.ofHours(1),
                Set.of("role"));
        final CognitoIdentityValidator validator = new CognitoIdentityValidator(
                TENANT, CONNECTION, ignored -> bearer -> verified());

        StepVerifier.create(validator.validate(new IdentityToken("bearer"), wrongKeys))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.POLICY_MISMATCH)
                .verify();
    }

    private static IdentityPolicy policy(final String tokenType, final Set<String> allowedClaims) {
        return new IdentityPolicy(
                TENANT,
                CONNECTION,
                ISSUER,
                "client",
                Set.of("RS256"),
                URI.create(ISSUER + "/.well-known/jwks.json"),
                Duration.ofMinutes(10),
                Duration.ofMinutes(5),
                tokenType,
                Duration.ofSeconds(30),
                Duration.ofHours(1),
                allowedClaims);
    }

    private static JwksVerifiedToken verified() {
        return new JwksVerifiedToken(
                "subject",
                ISSUER,
                List.of("client"),
                Instant.parse("2026-01-01T01:00:00Z"),
                Map.of("role", "reader", "private", "secret"));
    }
}
