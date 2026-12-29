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

package com.viveworks.appbase.service.web.oauth;

import com.nimbusds.jose.util.ResourceRetriever;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksTokenVerifier;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationException;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerificationPolicy;
import com.viveworks.appbase.client.cloud.identity.jwks.JwksVerifiedToken;
import com.viveworks.appbase.client.cloud.identity.jwks.NimbusJwksVerifier;

import java.time.Clock;
import java.time.Duration;
import java.util.Set;

/**
 * Compatibility adapter from service OAuth to the shared lower-layer Nimbus JWKS engine.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 1.0.0
 */
public final class NimbusTokenValidator implements TokenValidator {

    private final JwksTokenVerifier verifier;
    private final TokenKeyHasher hasher;

    /**
     * Creates a Nimbus-backed token validator.
     *
     * @param configuration OAuth endpoint and expected claims
     * @param hasher non-reversible token-key derivation
     */
    public NimbusTokenValidator(final OAuthConfiguration configuration, final TokenKeyHasher hasher) {
        this(configuration, hasher, null);
    }

    NimbusTokenValidator(
            final OAuthConfiguration configuration,
            final TokenKeyHasher hasher,
            final ResourceRetriever resourceRetriever)
    {
        this.hasher = java.util.Objects.requireNonNull(hasher, "hasher");
        final JwksVerificationPolicy policy = new JwksVerificationPolicy(
                configuration.jwksUri(),
                configuration.issuer(),
                "aud",
                configuration.audienceClaim(),
                Set.of("RS256"),
                null,
                null,
                JwksVerificationPolicy.DEFAULT_CACHE_TTL,
                Duration.ZERO,
                Duration.ofSeconds(configuration.tokenExpiryMarginSeconds()),
                null);
        this.verifier = new NimbusJwksVerifier(policy, resourceRetriever, Clock.systemUTC());
    }

    @Override
    public ValidationResult validate(final String rawToken) {
        final JwksVerifiedToken verified;
        try {
            verified = verifier.verify(rawToken);
        } catch (JwksVerificationException exception) {
            return mapFailure(exception);
        }
        return new ValidatedToken(
                verified.subject(),
                verified.issuer(),
                Set.copyOf(verified.audience()),
                verified.expiresAt(),
                verified.claims(),
                hasher.hash(rawToken));
    }

    private static ValidationFailure mapFailure(final JwksVerificationException failure) {
        return switch (failure.getReason()) {
            case MALFORMED, CLAIM_REJECTED -> rejected(
                    ValidationFailure.Reason.MALFORMED, "token is not a well-formed JWT");
            case INVALID_SIGNATURE, DISALLOWED_ALGORITHM -> rejected(
                    ValidationFailure.Reason.BAD_SIGNATURE, "signature verification failed");
            case INVALID_ISSUER -> rejected(
                    ValidationFailure.Reason.UNTRUSTED_ISSUER, "issuer is not trusted");
            case INVALID_AUDIENCE -> rejected(
                    ValidationFailure.Reason.AUDIENCE_MISMATCH,
                    "token audience does not include this resource server");
            case INVALID_TOKEN_TYPE -> rejected(
                    ValidationFailure.Reason.UNSUPPORTED_ALGORITHM, "token type is not supported");
            case KEY_UNAVAILABLE -> rejected(
                    ValidationFailure.Reason.PROVIDER_UNREACHABLE, "JWKS key source unavailable");
            case TOKEN_NOT_YET_VALID -> rejected(
                    ValidationFailure.Reason.EXPIRED, "token is not yet valid");
            case TOKEN_EXPIRED -> rejected(ValidationFailure.Reason.EXPIRED, "token has expired");
        };
    }

    private static ValidationFailure rejected(
            final ValidationFailure.Reason reason, final String detail)
    {
        return new ValidationFailure(reason, detail);
    }
}
