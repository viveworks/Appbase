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

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.util.Resource;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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
import com.viveworks.appbase.client.cloud.identity.jwks.NimbusJwksVerifier;
import com.viveworks.appbase.client.cloud.identity.testkit.IdentityValidatorContractTest;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Locale;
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
    private static final String SIGN_IN_CLIENT = "sign-in-client";
    private static final String RESOURCE = "api://resource";
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String ISSUER = "https://login.microsoftonline.com/" + DIRECTORY + "/v2.0";
    private static final URI KEYS = URI.create(
            "https://login.microsoftonline.com/" + DIRECTORY + "/discovery/v2.0/keys");

    private final AtomicInteger workStarts = new AtomicInteger();

    @Override
    protected IdentityValidator validator() {
        return new AzureAdIdentityValidator(TENANT, CONNECTION, DIRECTORY,
                SIGN_IN_CLIENT, RESOURCE, ignored -> bearer -> {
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

    private static IdentityPolicy policy(
            final String tenant, final String issuer, final URI keys,
            final Set<String> algorithms, final String tokenType)
    {
        return new IdentityPolicy(
                tenant, CONNECTION, issuer, RESOURCE, algorithms, keys,
                Duration.ofMinutes(10), Duration.ofMinutes(5), tokenType,
                Duration.ofSeconds(30), Duration.ofHours(1), Set.of("role"));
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
                TENANT, CONNECTION, DIRECTORY, SIGN_IN_CLIENT, RESOURCE, configured -> {
                    captured.set(AzureAdIdentityValidator.sharedPolicy(configured));
                    return ignored -> verified();
                });
        StepVerifier.create(adapter.validate(successfulToken(), policy()))
                .expectNext(expectedIdentity())
                .verifyComplete();
        assertEquals(KEYS, captured.get().jwksUri());
        assertEquals(ISSUER, captured.get().issuer());
        assertEquals("aud", captured.get().audienceClaim());
        assertEquals(RESOURCE, captured.get().audience());
        assertEquals("ver", captured.get().tokenTypeClaim());
        assertEquals("2.0", captured.get().tokenType());
    }

    @Test
    void rejectsMultiTenantAuthoritySelectors() {
        assertThrows(IllegalArgumentException.class,
                () -> new AzureAdIdentityValidator(TENANT, CONNECTION, "common",
                        SIGN_IN_CLIENT, RESOURCE));
        assertThrows(IllegalArgumentException.class,
                () -> new AzureAdIdentityValidator(TENANT, CONNECTION, "../other",
                        SIGN_IN_CLIENT, RESOURCE));
    }

    @Test
    void rejectsOverlappingSignInAndResourceAudiences() {
        assertThrows(IllegalArgumentException.class,
                () -> new AzureAdIdentityValidator(TENANT, CONNECTION, DIRECTORY,
                        SIGN_IN_CLIENT, SIGN_IN_CLIENT));
    }

    @Test
    void rejectsCaseVariantSpellingsOfTheSameClientGuid() {
        final String clientId = "01234567-89ab-cdef-0123-456789abcdef";
        assertThrows(IllegalArgumentException.class,
                () -> new AzureAdIdentityValidator(TENANT, CONNECTION, DIRECTORY,
                        clientId.toUpperCase(Locale.ROOT), clientId));
    }

    @Test
    void rejectsSignInAudiencePolicyBeforeVerification() {
        final IdentityPolicy signInPolicy = new IdentityPolicy(
                TENANT, CONNECTION, ISSUER, SIGN_IN_CLIENT, Set.of("RS256"), KEYS,
                Duration.ofMinutes(10), Duration.ofMinutes(5), "access",
                Duration.ofSeconds(30), Duration.ofHours(1), Set.of("role"));
        StepVerifier.create(validator().validate(successfulToken(), signInPolicy))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.INVALID_AUDIENCE)
                .verify();
        assertEquals(0, workStarts.get());
    }

    @Test
    void verifiesSignedResourceTokenAndRejectsSignedIdAndForeignAudienceTokens() throws Exception {
        final RSAKey key = new RSAKeyGenerator(2048).keyID("fixture-key").generate();
        final JWKSet published = new JWKSet(key.toPublicJWK());
        final AzureAdIdentityValidator adapter = new AzureAdIdentityValidator(
                TENANT, CONNECTION, DIRECTORY, SIGN_IN_CLIENT, RESOURCE,
                configured -> new NimbusJwksVerifier(
                        AzureAdIdentityValidator.sharedPolicy(configured),
                        url -> new Resource(published.toString(), "application/json"),
                        Clock.fixed(NOW, ZoneOffset.UTC)));

        StepVerifier.create(adapter.validate(new IdentityToken(signedToken(key, RESOURCE)), policy()))
                .expectNext(expectedIdentity())
                .verifyComplete();
        assertRejectedAudience(adapter, signedToken(key, SIGN_IN_CLIENT));
        assertRejectedAudience(adapter, signedToken(key, "api://foreign"));
    }

    private static void assertRejectedAudience(
            final AzureAdIdentityValidator adapter, final String bearer)
    {
        StepVerifier.create(adapter.validate(new IdentityToken(bearer), policy(
                TENANT, ISSUER, KEYS, Set.of("RS256"), "access")))
                .expectErrorMatches(error -> error instanceof IdentityValidationException &&
                        ((IdentityValidationException) error).getReason() ==
                                IdentityValidationFailureReason.INVALID_AUDIENCE)
                .verify();
    }

    private static String signedToken(final RSAKey key, final String audience) throws Exception {
        final JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("subject")
                .issuer(ISSUER)
                .audience(audience)
                .claim("ver", "2.0")
                .claim("role", "reader")
                .issueTime(Date.from(NOW))
                .expirationTime(Date.from(NOW.plusSeconds(300)))
                .build();
        final SignedJWT token = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        token.sign(new RSASSASigner(key));
        return token.serialize();
    }

    private static JwksVerifiedToken verified() {
        return new JwksVerifiedToken(
                "subject", ISSUER, List.of(RESOURCE),
                Instant.parse("2026-01-01T01:00:00Z"),
                Map.of("role", "reader", "private", "secret"));
    }
}
