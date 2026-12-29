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

import java.net.URI;
import java.time.Duration;
import java.util.Set;

import com.nimbusds.jose.jwk.source.JWKSourceBuilder;

/**
 * Exact claim and bounded JWKS-cache policy consumed by {@link NimbusJwksVerifier}.
 *
 * @author Navaneeth Mysore G
 * @param jwksUri exact HTTPS key-set endpoint
 * @param issuer exact trusted issuer
 * @param audienceClaim claim containing the audience selector
 * @param audience exact audience value
 * @param allowedAlgorithms signing algorithm allowlist
 * @param tokenTypeClaim optional provider token-type claim
 * @param tokenType optional exact provider token type
 * @param cacheTtl bounded key-cache lifetime
 * @param rotationGrace bounded stale-key provider-outage grace
 * @param clockSkew bounded time tolerance
 * @param maxTokenAge optional maximum age from {@code iat}
 * @since 2.0.0
 */
public record JwksVerificationPolicy(
        URI jwksUri,
        String issuer,
        String audienceClaim,
        String audience,
        Set<String> allowedAlgorithms,
        String tokenTypeClaim,
        String tokenType,
        Duration cacheTtl,
        Duration rotationGrace,
        Duration clockSkew,
        Duration maxTokenAge)
{

    /**
 * Nimbus default cache lifetime used by the compatibility adapter.
 */
    public static final Duration DEFAULT_CACHE_TTL =
            Duration.ofMillis(JWKSourceBuilder.DEFAULT_CACHE_TIME_TO_LIVE);

    private static final int MAX_TEXT_LENGTH = 2048;
    private static final Duration MAX_DURATION = Duration.ofDays(1);

    /**
 * Creates a validated, immutable verification policy.
 */
    public JwksVerificationPolicy(
            final URI jwksUri,
            final String issuer,
            final String audienceClaim,
            final String audience,
            final Set<String> allowedAlgorithms,
            final String tokenTypeClaim,
            final String tokenType,
            final Duration cacheTtl,
            final Duration rotationGrace,
            final Duration clockSkew,
            final Duration maxTokenAge)
    {
        if (jwksUri == null || !"https".equalsIgnoreCase(jwksUri.getScheme()) || jwksUri.getHost() == null) {
            throw new IllegalArgumentException("jwksUri must be an absolute HTTPS URI");
        }
        this.jwksUri = jwksUri;
        this.issuer = requireText(issuer, "issuer");
        this.audienceClaim = requireText(audienceClaim, "audienceClaim");
        this.audience = requireText(audience, "audience");
        if (allowedAlgorithms == null || allowedAlgorithms.isEmpty()) {
            throw new IllegalArgumentException("allowedAlgorithms must not be empty");
        }
        this.allowedAlgorithms = Set.copyOf(allowedAlgorithms);
        if ((tokenTypeClaim == null) != (tokenType == null)) {
            throw new IllegalArgumentException("token type claim and value must both be present or absent");
        }
        if (tokenTypeClaim != null) {
            this.tokenTypeClaim = requireText(tokenTypeClaim, "tokenTypeClaim");
            this.tokenType = requireText(tokenType, "tokenType");
        } else {
            this.tokenTypeClaim = null;
            this.tokenType = null;
        }
        this.cacheTtl = requireDuration(cacheTtl, true, "cacheTtl");
        this.rotationGrace = requireDuration(rotationGrace, false, "rotationGrace");
        this.clockSkew = requireDuration(clockSkew, false, "clockSkew");
        if (maxTokenAge != null) {
            this.maxTokenAge = requireDuration(maxTokenAge, true, "maxTokenAge");
        } else {
            this.maxTokenAge = null;
        }
    }

    private static String requireText(final String value, final String name) {
        if (value == null || value.isBlank() || value.length() > MAX_TEXT_LENGTH ||
                value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException(name + " must be bounded non-control text");
        }
        return value;
    }

    private static Duration requireDuration(final Duration value, final boolean positive, final String name) {
        if (value == null || value.isNegative() || (positive && value.isZero()) ||
                value.compareTo(MAX_DURATION) > 0)
        {
            throw new IllegalArgumentException(name + " is outside its bounded range");
        }
        return value;
    }
}
