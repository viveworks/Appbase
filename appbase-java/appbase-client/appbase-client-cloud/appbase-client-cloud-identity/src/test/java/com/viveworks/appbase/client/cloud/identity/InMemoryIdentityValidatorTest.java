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

import com.viveworks.appbase.client.cloud.identity.testkit.IdentityValidatorContractTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

class InMemoryIdentityValidatorTest extends IdentityValidatorContractTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final String TENANT = "tenant";
    private static final String CONNECTION = "connection";
    private static final String ISSUER = "https://identity.example";
    private static final String AUDIENCE = "appbase";
    private static final String ALGORITHM = "RS256";
    private static final String KEY = "key-1";
    private static final String TOKEN_TYPE = "JWT";

    private InMemoryIdentityValidator fake;
    private IdentityPolicy policy;
    private IdentityToken success;
    private ValidatedIdentity expected;
    private Map<IdentityValidationFailureReason, IdentityToken> failures;

    @BeforeEach
    void setUp() {
        fake = new InMemoryIdentityValidator(Clock.fixed(NOW, ZoneOffset.UTC));
        policy = policy(TENANT, CONNECTION, ISSUER, AUDIENCE, Set.of(ALGORITHM), TOKEN_TYPE, Set.of("role"));
        expected = new ValidatedIdentity("subject", Map.of("role", "reader"));
        success = token("success");
        fake.activateKey(TENANT, CONNECTION, KEY);
        register(success, TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY, TOKEN_TYPE,
                NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected);
        failures = new EnumMap<>(IdentityValidationFailureReason.class);
        registerFailures();
    }

    @Override
    protected IdentityValidator validator() {
        return fake;
    }

    @Override
    protected IdentityPolicy policy() {
        return policy;
    }

    private static IdentityPolicy policy(
            final String tenantId,
            final String connectionId,
            final String issuer,
            final String audience,
            final Set<String> algorithms,
            final String tokenType,
            final Set<String> claims)
    {
        return new IdentityPolicy(
                tenantId, connectionId, issuer, audience, algorithms,
                URI.create("https://identity.example/jwks"), Duration.ofMinutes(5), Duration.ofMinutes(5),
                tokenType, Duration.ofSeconds(30), Duration.ofHours(1), claims);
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
        return fake.getValidationCount();
    }

    @Test
    void rotationInvalidatesTheOldKeyAndActivatesTheNewOne() {
        fake.replaceActiveKey(TENANT, CONNECTION, "key-2");
        StepVerifier.create(fake.validate(success, policy))
                .expectErrorMatches(failure -> reason(failure) == IdentityValidationFailureReason.KEY_UNAVAILABLE)
                .verify();
        fake.activateKey(TENANT, CONNECTION, KEY);
        StepVerifier.create(fake.validate(success, policy)).expectNext(expected).verifyComplete();
    }

    @Test
    void tenantScopeCannotCrossConnections() {
        final IdentityPolicy otherConnection = policy(
                TENANT, "other-connection", ISSUER, AUDIENCE, Set.of(ALGORITHM), TOKEN_TYPE, Set.of("role"));
        StepVerifier.create(fake.validate(success, otherConnection))
                .expectErrorMatches(failure -> reason(failure) == IdentityValidationFailureReason.POLICY_MISMATCH)
                .verify();
    }

    @Test
    void oneRequestedValueProducesOneValidation() {
        final long before = fake.getValidationCount();
        StepVerifier.create(fake.validate(success, policy), 0)
                .thenRequest(1)
                .expectNext(expected)
                .verifyComplete();
        Assertions.assertEquals(before + 1, fake.getValidationCount());
    }

    private void registerFailures() {
        failures.put(IdentityValidationFailureReason.UNKNOWN_TOKEN, token("unknown"));
        failures.put(IdentityValidationFailureReason.INVALID_SIGNATURE,
                registerFixture("signature", TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), false, expected));
        failures.put(IdentityValidationFailureReason.INVALID_ISSUER,
                registerFixture("issuer", TENANT, CONNECTION, "https://other.example", AUDIENCE, ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected));
        failures.put(IdentityValidationFailureReason.INVALID_AUDIENCE,
                registerFixture("audience", TENANT, CONNECTION, ISSUER, "other-app", ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected));
        failures.put(IdentityValidationFailureReason.DISALLOWED_ALGORITHM,
                registerFixture("algorithm", TENANT, CONNECTION, ISSUER, AUDIENCE, "ES256", KEY,
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected));
        failures.put(IdentityValidationFailureReason.INVALID_TOKEN_TYPE,
                registerFixture("type", TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY,
                        "at-jwt", NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected));
        failures.put(IdentityValidationFailureReason.KEY_UNAVAILABLE,
                registerFixture("key", TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, "missing-key",
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected));
        failures.put(IdentityValidationFailureReason.TOKEN_NOT_YET_VALID,
                registerFixture("future", TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.plusSeconds(60), NOW.plusSeconds(90), NOW.plusSeconds(600), true, expected));
        failures.put(IdentityValidationFailureReason.TOKEN_EXPIRED,
                registerFixture("expired", TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.minusSeconds(7200), NOW.minusSeconds(7100), NOW.minusSeconds(3600), true, expected));
        failures.put(IdentityValidationFailureReason.CLAIM_REJECTED,
                registerFixture("claim", TENANT, CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true,
                        new ValidatedIdentity("subject", Map.of("unexpected", "value"))));
        failures.put(IdentityValidationFailureReason.POLICY_MISMATCH,
                registerFixture("scope", "other-tenant", CONNECTION, ISSUER, AUDIENCE, ALGORITHM, KEY,
                        TOKEN_TYPE, NOW.minusSeconds(60), NOW.minusSeconds(30), NOW.plusSeconds(600), true, expected));
    }

    private IdentityToken registerFixture(
            final String name,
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
        final IdentityToken token = token(name);
        register(token, tenantId, connectionId, issuer, audience, algorithm, keyId, tokenType,
                issuedAt, notBefore, expiresAt, signatureValid, identity);
        return token;
    }

    private void register(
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
        fake.register(token, tenantId, connectionId, issuer, audience, algorithm, keyId, tokenType,
                issuedAt, notBefore, expiresAt, signatureValid, identity);
    }

    private static IdentityToken token(final String name) {
        return new IdentityToken("test-bearer-" + name);
    }

    private static IdentityValidationFailureReason reason(final Throwable failure) {
        return ((IdentityValidationException) failure).getReason();
    }
}
