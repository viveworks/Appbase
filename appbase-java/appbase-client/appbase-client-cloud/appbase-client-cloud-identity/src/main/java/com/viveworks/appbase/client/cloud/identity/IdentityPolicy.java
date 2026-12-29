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

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable tenant/connection-scoped validation policy. Every security-sensitive selector is
 * exact or allowlisted, and every cache, rotation, and time tolerance is finitely bounded.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class IdentityPolicy {

    private static final int MAX_TEXT_LENGTH = 2048;
    private static final Duration MAX_CACHE_TTL = Duration.ofHours(24);
    private static final Duration MAX_ROTATION_GRACE = Duration.ofHours(24);
    private static final Duration MAX_CLOCK_SKEW = Duration.ofMinutes(5);
    private static final Duration MAX_TOKEN_AGE = Duration.ofHours(24);

    private final String tenantId;
    private final String connectionId;
    private final String issuer;
    private final String audience;
    private final Set<String> allowedAlgorithms;
    private final URI jwksUri;
    private final Duration jwksCacheTtl;
    private final Duration keyRotationGrace;
    private final String tokenType;
    private final Duration clockSkew;
    private final Duration maxTokenAge;
    private final Set<String> allowedClaims;

    public IdentityPolicy(
            final String tenantId,
            final String connectionId,
            final String issuer,
            final String audience,
            final Set<String> allowedAlgorithms,
            final URI jwksUri,
            final Duration jwksCacheTtl,
            final Duration keyRotationGrace,
            final String tokenType,
            final Duration clockSkew,
            final Duration maxTokenAge,
            final Set<String> allowedClaims)
    {
        this.tenantId = SafeIdentifiers.require(tenantId, "tenantId");
        this.connectionId = SafeIdentifiers.require(connectionId, "connectionId");
        this.issuer = requireText(issuer, "issuer");
        this.audience = requireText(audience, "audience");
        this.allowedAlgorithms = immutableIdentifiers(allowedAlgorithms, "algorithm", false);
        this.jwksUri = requireJwksUri(jwksUri);
        this.jwksCacheTtl = requireDuration(jwksCacheTtl, Duration.ofSeconds(1), MAX_CACHE_TTL, "jwksCacheTtl");
        this.keyRotationGrace = requireDuration(
                keyRotationGrace, Duration.ZERO, MAX_ROTATION_GRACE, "keyRotationGrace");
        this.tokenType = SafeIdentifiers.require(tokenType, "tokenType");
        this.clockSkew = requireDuration(clockSkew, Duration.ZERO, MAX_CLOCK_SKEW, "clockSkew");
        this.maxTokenAge = requireDuration(maxTokenAge, Duration.ofSeconds(1), MAX_TOKEN_AGE, "maxTokenAge");
        this.allowedClaims = immutableIdentifiers(allowedClaims, "claimName", true);
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getConnectionId() {
        return connectionId;
    }

    public String getIssuer() {
        return issuer;
    }

    public String getAudience() {
        return audience;
    }

    public Set<String> getAllowedAlgorithms() {
        return allowedAlgorithms;
    }

    public URI getJwksUri() {
        return jwksUri;
    }

    public Duration getJwksCacheTtl() {
        return jwksCacheTtl;
    }

    public Duration getKeyRotationGrace() {
        return keyRotationGrace;
    }

    public String getTokenType() {
        return tokenType;
    }

    public Duration getClockSkew() {
        return clockSkew;
    }

    public Duration getMaxTokenAge() {
        return maxTokenAge;
    }

    public Set<String> getAllowedClaims() {
        return allowedClaims;
    }

    private static String requireText(final String value, final String argumentName) {
        if (value == null || value.isBlank() || value.length() > MAX_TEXT_LENGTH ||
                value.codePoints().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException(
                    argumentName + " must be non-blank, bounded, and free of control characters");
        }
        return value;
    }

    private static Set<String> immutableIdentifiers(
            final Set<String> values, final String argumentName, final boolean allowEmpty)
    {
        if (values == null || (!allowEmpty && values.isEmpty())) {
            throw new IllegalArgumentException(argumentName + " allowlist must not be empty");
        }
        final Set<String> copy = new LinkedHashSet<>();
        values.forEach(value -> copy.add(SafeIdentifiers.require(value, argumentName)));
        return Collections.unmodifiableSet(copy);
    }

    private static URI requireJwksUri(final URI value) {
        if (value == null || !"https".equalsIgnoreCase(value.getScheme()) || value.getHost() == null ||
                value.getUserInfo() != null || value.getFragment() != null)
        {
            throw new IllegalArgumentException("jwksUri must be an absolute HTTPS URI without user info or fragment");
        }
        return value;
    }

    private static Duration requireDuration(
            final Duration value, final Duration minimum, final Duration maximum, final String argumentName)
    {
        Objects.requireNonNull(value, argumentName);
        if (value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(argumentName + " is outside its bounded range");
        }
        return value;
    }
}
