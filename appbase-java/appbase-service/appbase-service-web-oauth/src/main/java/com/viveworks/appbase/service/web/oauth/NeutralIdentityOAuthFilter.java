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

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Opt-in servlet adapter from the web OAuth boundary to provider-neutral identity validation.
 *
 * <p>This path is deliberately separate from {@link OAuthFilter}: it exposes only the safe
 * {@link ValidatedIdentity} projection, never fabricates legacy token metadata, and has no outer
 * raw-token cache. The supplied validator owns provider/JWKS cache policy. Blocking is confined to
 * this inherently synchronous servlet boundary and is limited by the explicit validation timeout.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class NeutralIdentityOAuthFilter implements jakarta.servlet.Filter {

    /** Request attribute containing the provider-neutral validated identity. */
    public static final String VALIDATED_IDENTITY_ATTRIBUTE =
            "com.viveworks.appbase.service.web.oauth.validatedIdentity";

    private static final String BEARER_PREFIX = "Bearer ";
    private static final char SEPARATOR = Character.MIN_VALUE;

    private final IdentityValidator validator;
    private final IdentityPolicy policy;
    private final Duration validationTimeout;

    /**
     * Creates the neutral servlet adapter.
     *
     * @param validator provider-neutral validator
     * @param policy fixed tenant/connection-scoped validation policy
     * @param validationTimeout positive finite wait bound at the servlet boundary
     */
    public NeutralIdentityOAuthFilter(final IdentityValidator validator, final IdentityPolicy policy,
            final Duration validationTimeout)
    {
        this.validator = Objects.requireNonNull(validator, "validator");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.validationTimeout = requirePositive(validationTimeout);
    }

    @Override
    public void doFilter(final ServletRequest servletRequest, final ServletResponse servletResponse,
            final FilterChain chain) throws IOException, ServletException
    {
        final HttpServletRequest request = (HttpServletRequest) servletRequest;
        final HttpServletResponse response = (HttpServletResponse) servletResponse;
        final String rawToken = bearerToken(request.getHeader("Authorization"));
        if (rawToken == null) {
            unauthorized(response);
            return;
        }

        final Optional<ValidatedIdentity> identity = validate(rawToken);
        if (identity.isEmpty()) {
            unauthorized(response);
            return;
        }
        request.setAttribute(VALIDATED_IDENTITY_ATTRIBUTE, identity.get());
        chain.doFilter(request, response);
    }

    /** Fail closed for provider failures, invalid tokens, and the explicit servlet timeout. */
    @SuppressWarnings("checkstyle:IllegalCatch")
    private Optional<ValidatedIdentity> validate(final String rawToken) {
        try {
            return validator.validate(new IdentityToken(rawToken), policy).blockOptional(validationTimeout);
        } catch (final RuntimeException exception) {
            return Optional.empty();
        }
    }

    private static Duration requirePositive(final Duration timeout) {
        final Duration value = Objects.requireNonNull(timeout, "validationTimeout");
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("validationTimeout must be positive");
        }
        return value;
    }

    private static String bearerToken(final String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.length() <= BEARER_PREFIX.length() ||
                !authorizationHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length()))
        {
            return null;
        }
        final String token = authorizationHeader.substring(BEARER_PREFIX.length()).trim();
        return token.isEmpty() || token.indexOf(SEPARATOR) >= 0 ? null : token;
    }

    private static void unauthorized(final HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
    }
}
