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
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationException;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationFailureReason;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationPolicy;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerifiedToken;
import com.viveworks.appbase.client.cloud.identity.testkit.IdentityValidatorContractTest;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AzureAdIdentityValidatorTest extends IdentityValidatorContractTest {

    private static final String TENANT = "tenant";
    private static final String CONNECTION = "entra";
    private static final String DIRECTORY = "01234567-89ab-cdef-0123-456789abcdef";
    private static final String ISSUER = "https://login.microsoftonline.com/" + DIRECTORY + "/v2.0";
    private static final URI KEYS = URI.create(
            "https://login.microsoftonline.com/" + DIRECTORY + "/discovery/v2.0/keys");

    private final AtomicInteger workStarts = new AtomicInteger();

    @Override
    protected IdentityValidator validator() {
        return new AzureAdIdentityValidator(TENANT, CONNECTION, DIRECTORY, ignored -> bearer -> {
            workStarts.incrementAndGet();
            if ("ok".equals(bearer)) {
                return verified();
            }
            final IdentityValidationFailureReason reason = IdentityValidationFailureReason.valueOf(bearer);
            final JwksVerificationFailureReason mapped = reason == IdentityValidationFailureReason.UNKNOWN_TOKEN ?
                    JwksVerificationFailureReason.MALFORMED : JwksVerificationFailureReason.valueOf(reason.name());
            throw JwksVerificationException.forReason(mapped);
        });
    }

    @Override
    protected IdentityPolicy policy() {
        return policy(TENANT, ISSUER, KEYS, Set.of("RS256"), "access");
    }

    @Override
    protected IdentityPolicy policyForFailure(final IdentityValidationFailureReason reason) {
        return switch (reason) {
            case POLICY_MISMATCH -> policy("other", ISSUER, KEYS, Set.of("RS256"), "access");
            case INVALID_TOKEN_TYPE -> policy(TENANT, ISSUER, KEYS, Set.of("RS256"), "id");
            case DISALLOWED_ALGORITHM -> policy(TENANT, ISSUER, KEYS, Set.of("ES256"), "access");
            case INVALID_ISSUER -> policy(TENANT, "https://login.microsoftonline.com/common/v2.0",
                    KEYS, Set.of("RS256"), "access");
            default -> policy();
        };
    }

    @Override
    protected IdentityToken successfulToken() {
        return new IdentityToken("ok");
    }

    @Override
    protected ValidatedIdentity expectedIdentity() {
        return new ValidatedIdentity("subject", Map.of("role", "reader"));
    }

    @Override
    protected IdentityToken tokenFailingWith(final IdentityValidationFailureReason reason) {
        return new IdentityToken(reason.name());
    }

    @Override
    protected long workStartCount() {
        return workStarts.get();
    }

    @Test
    void rejectsForeignKeyEndpointBeforeFetchingKeys() {
        final IdentityPolicy foreign = policy(TENANT, ISSUER,
                URI.create("https://example.test/keys"), Set.of("RS256"), "access");
        StepVerifier.create(validator().validate(successfulToken(), foreign))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.POLICY_MISMATCH)
                .verify();
        assertEquals(0, workStarts.get());
    }

    @Test
    void pinsTheV2VersionClaimAndExactAudienceInTheSharedEngine() {
        final AtomicReference<JwksVerificationPolicy> captured = new AtomicReference<>();
        final AzureAdIdentityValidator adapter = new AzureAdIdentityValidator(
                TENANT, CONNECTION, DIRECTORY, configured -> {
                    captured.set(AzureAdIdentityValidator.sharedPolicy(configured));
                    return ignored -> verified();
                });
        StepVerifier.create(adapter.validate(successfulToken(), policy()))
                .expectNext(expectedIdentity())
                .verifyComplete();
        assertEquals(KEYS, captured.get().jwksUri());
        assertEquals(ISSUER, captured.get().issuer());
        assertEquals("aud", captured.get().audienceClaim());
        assertEquals("ver", captured.get().tokenTypeClaim());
        assertEquals("2.0", captured.get().tokenType());
    }

    @Test
    void rejectsMultiTenantAuthoritySelectors() {
        assertThrows(IllegalArgumentException.class,
                () -> new AzureAdIdentityValidator(TENANT, CONNECTION, "common"));
        assertThrows(IllegalArgumentException.class,
                () -> new AzureAdIdentityValidator(TENANT, CONNECTION, "../other"));
    }

    private static IdentityPolicy policy(
            final String tenant, final String issuer, final URI keys,
            final Set<String> algorithms, final String tokenType)
    {
        return new IdentityPolicy(
                tenant, CONNECTION, issuer, "api://resource", algorithms, keys,
                Duration.ofMinutes(10), Duration.ofMinutes(5), tokenType,
                Duration.ofSeconds(30), Duration.ofHours(1), Set.of("role"));
    }

    private static JwksVerifiedToken verified() {
        return new JwksVerifiedToken(
                "subject", ISSUER, List.of("api://resource"),
                Instant.parse("2026-01-01T01:00:00Z"),
                Map.of("role", "reader", "private", "secret"));
    }
}
