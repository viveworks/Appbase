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

package com.viveworks.appbase.client.cloud.identity.jwks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.util.Resource;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

class NimbusJwksVerifierTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void validatesClaimsAndRefreshesAnUnknownRotatedKey() throws Exception {
        final RSAKey first = key("first");
        final RSAKey rotated = key("rotated");
        final AtomicReference<JWKSet> published = new AtomicReference<>(publicSet(first));
        final NimbusJwksVerifier verifier = verifier(published);

        assertEquals("subject", verifier.verify(token(first, "client")).subject());
        published.set(publicSet(first, rotated));

        assertEquals("subject", verifier.verify(token(rotated, "client")).subject());
    }

    @Test
    void rejectsWrongAudienceWithOnlyAStableReason() throws Exception {
        final RSAKey key = key("key");
        final NimbusJwksVerifier verifier = verifier(new AtomicReference<>(publicSet(key)));

        final JwksVerificationException failure = assertThrows(
                JwksVerificationException.class, () -> verifier.verify(token(key, "other-client")));

        assertEquals(JwksVerificationFailureReason.INVALID_AUDIENCE, failure.getReason());
        assertEquals("JWKS verification failed: INVALID_AUDIENCE", failure.getMessage());
    }

    @Test
    void rejectsDisallowedAlgorithmsBeforeKeySelection() throws Exception {
        final RSAKey key = key("key");
        final SignedJWT token = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS512).keyID(key.getKeyID()).build(), claims("client"));
        token.sign(new RSASSASigner(key));

        final JwksVerificationException failure = assertThrows(
                JwksVerificationException.class,
                () -> verifier(new AtomicReference<>(publicSet(key))).verify(token.serialize()));

        assertEquals(JwksVerificationFailureReason.DISALLOWED_ALGORITHM, failure.getReason());
    }

    private static NimbusJwksVerifier verifier(final AtomicReference<JWKSet> published) {
        final JwksVerificationPolicy policy = new JwksVerificationPolicy(
                URI.create("https://issuer.example/keys"),
                "https://issuer.example",
                "aud",
                "client",
                Set.of("RS256"),
                null,
                null,
                Duration.ofMinutes(10),
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                null);
        return new NimbusJwksVerifier(
                policy,
                url -> new Resource(published.get().toString(), "application/json"),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static String token(final RSAKey key, final String audience) throws Exception {
        final SignedJWT token = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims(audience));
        token.sign(new RSASSASigner(key));
        return token.serialize();
    }

    private static JWTClaimsSet claims(final String audience) {
        return new JWTClaimsSet.Builder()
                .subject("subject")
                .issuer("https://issuer.example")
                .audience(audience)
                .expirationTime(Date.from(NOW.plusSeconds(300)))
                .build();
    }

    private static RSAKey key(final String keyId) throws Exception {
        return new RSAKeyGenerator(2048).keyID(keyId).generate();
    }

    private static JWKSet publicSet(final RSAKey... keys) {
        final com.nimbusds.jose.jwk.JWK[] publicKeys = new com.nimbusds.jose.jwk.JWK[keys.length];
        for (int index = 0; index < keys.length; index++) {
            publicKeys[index] = keys[index].toPublicJWK();
        }
        return new JWKSet(java.util.List.of(publicKeys));
    }
}
