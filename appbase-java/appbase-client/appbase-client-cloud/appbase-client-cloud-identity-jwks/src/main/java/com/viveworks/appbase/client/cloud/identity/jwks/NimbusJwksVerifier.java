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

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.KeySourceException;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.ResourceRetriever;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.ConfigurableJWTProcessor;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;

import java.net.MalformedURLException;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Nimbus-backed shared verifier with bounded caching, rotation grace, and sanitized failures.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class NimbusJwksVerifier implements JwksTokenVerifier {

    private static final long MAX_CACHE_REFRESH_MILLIS = 30_000L;

    private final JwksVerificationPolicy policy;
    private final Clock clock;
    private final ConfigurableJWTProcessor<SecurityContext> processor;

    /**
 * Creates a verifier using the runtime HTTPS and UTC clock.
 */
    public NimbusJwksVerifier(final JwksVerificationPolicy policy) {
        this(policy, null, Clock.systemUTC());
    }

    /**
 * Creates a verifier with injectable key retrieval and time for bounded compatibility tests.
 */
    public NimbusJwksVerifier(
            final JwksVerificationPolicy policy,
            final ResourceRetriever resourceRetriever,
            final Clock clock)
    {
        this.policy = java.util.Objects.requireNonNull(policy, "policy");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.processor = processor(jwkSource(policy, resourceRetriever), policy.allowedAlgorithms());
    }

    @Override
    public JwksVerifiedToken verify(final String bearer) {
        final SignedJWT jwt;
        try {
            jwt = SignedJWT.parse(bearer);
        } catch (ParseException exception) {
            throw failure(JwksVerificationFailureReason.MALFORMED);
        }
        if (!policy.allowedAlgorithms().contains(jwt.getHeader().getAlgorithm().getName())) {
            throw failure(JwksVerificationFailureReason.DISALLOWED_ALGORITHM);
        }

        final JWTClaimsSet claims;
        try {
            claims = processor.process(jwt, null);
        } catch (KeySourceException exception) {
            throw failure(JwksVerificationFailureReason.KEY_UNAVAILABLE);
        } catch (BadJOSEException | JOSEException exception) {
            throw failure(JwksVerificationFailureReason.INVALID_SIGNATURE);
        }
        return validateClaims(claims);
    }

    private JwksVerifiedToken validateClaims(final JWTClaimsSet claims) {
        final Instant now = clock.instant();
        final Date expiration = claims.getExpirationTime();
        if (expiration == null || now.isAfter(expiration.toInstant().plus(policy.clockSkew()))) {
            throw failure(JwksVerificationFailureReason.TOKEN_EXPIRED);
        }
        final Date notBefore = claims.getNotBeforeTime();
        if (notBefore != null && now.isBefore(notBefore.toInstant().minus(policy.clockSkew()))) {
            throw failure(JwksVerificationFailureReason.TOKEN_NOT_YET_VALID);
        }
        requireTokenAge(claims, now);
        if (!policy.issuer().equals(claims.getIssuer())) {
            throw failure(JwksVerificationFailureReason.INVALID_ISSUER);
        }
        final List<String> audience = audience(claims);
        if (!audience.contains(policy.audience())) {
            throw failure(JwksVerificationFailureReason.INVALID_AUDIENCE);
        }
        requireTokenType(claims);
        if (claims.getSubject() == null || claims.getSubject().isBlank()) {
            throw failure(JwksVerificationFailureReason.CLAIM_REJECTED);
        }
        return new JwksVerifiedToken(
                claims.getSubject(), claims.getIssuer(), audience, expiration.toInstant(), claims.getClaims());
    }

    private void requireTokenAge(final JWTClaimsSet claims, final Instant now) {
        if (policy.maxTokenAge() == null) {
            return;
        }
        final Date issuedAt = claims.getIssueTime();
        if (issuedAt == null) {
            throw failure(JwksVerificationFailureReason.CLAIM_REJECTED);
        }
        if (now.isBefore(issuedAt.toInstant().minus(policy.clockSkew()))) {
            throw failure(JwksVerificationFailureReason.TOKEN_NOT_YET_VALID);
        }
        if (now.isAfter(issuedAt.toInstant().plus(policy.maxTokenAge()).plus(policy.clockSkew()))) {
            throw failure(JwksVerificationFailureReason.TOKEN_EXPIRED);
        }
    }

    private List<String> audience(final JWTClaimsSet claims) {
        if ("aud".equals(policy.audienceClaim())) {
            final List<String> audience = claims.getAudience();
            return audience == null ? List.of() : audience;
        }
        try {
            final String value = claims.getStringClaim(policy.audienceClaim());
            return value == null ? List.of() : List.of(value);
        } catch (ParseException exception) {
            throw failure(JwksVerificationFailureReason.CLAIM_REJECTED);
        }
    }

    private void requireTokenType(final JWTClaimsSet claims) {
        if (policy.tokenTypeClaim() == null) {
            return;
        }
        try {
            if (!policy.tokenType().equals(claims.getStringClaim(policy.tokenTypeClaim()))) {
                throw failure(JwksVerificationFailureReason.INVALID_TOKEN_TYPE);
            }
        } catch (ParseException exception) {
            throw failure(JwksVerificationFailureReason.INVALID_TOKEN_TYPE);
        }
    }

    private static ConfigurableJWTProcessor<SecurityContext> processor(
            final JWKSource<SecurityContext> keys, final Set<String> algorithmNames)
    {
        final Set<JWSAlgorithm> algorithms = new LinkedHashSet<>();
        algorithmNames.forEach(name -> algorithms.add(JWSAlgorithm.parse(name)));
        final DefaultJWTProcessor<SecurityContext> result = new DefaultJWTProcessor<>();
        result.setJWSKeySelector(new JWSVerificationKeySelector<>(algorithms, keys));
        result.setJWTClaimsSetVerifier((claims, context) -> { });
        return result;
    }

    private static JWKSource<SecurityContext> jwkSource(
            final JwksVerificationPolicy policy, final ResourceRetriever resourceRetriever)
    {
        try {
            final JWKSourceBuilder<SecurityContext> builder = resourceRetriever == null ?
                    JWKSourceBuilder.create(policy.jwksUri().toURL()) :
                    JWKSourceBuilder.create(policy.jwksUri().toURL(), resourceRetriever);
            builder.cache(
                    policy.cacheTtl().toMillis(),
                    Math.min(policy.cacheTtl().toMillis(), MAX_CACHE_REFRESH_MILLIS));
            if (!policy.rotationGrace().isZero()) {
                builder.outageTolerant(policy.rotationGrace().toMillis());
            }
            return builder.build();
        } catch (MalformedURLException exception) {
            throw new IllegalArgumentException("jwksUri is not a valid URL", exception);
        }
    }

    private static JwksVerificationException failure(final JwksVerificationFailureReason reason) {
        return JwksVerificationException.forReason(reason);
    }
}
