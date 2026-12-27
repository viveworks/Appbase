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

package com.viveworks.appbase.service.web.oauth.reactive;

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import com.viveworks.appbase.service.exchange.AppbaseServiceExchange;
import com.viveworks.appbase.service.web.oauth.NeutralIdentityOAuthFilter;
import java.util.Objects;
import java.util.Optional;
import reactor.core.publisher.Mono;

/**
 * Opt-in non-blocking web adapter for the provider-neutral identity SPI.
 *
 * <p>The validator {@link Mono} is composed directly: this class never blocks, never moves neutral
 * validation to a blocking scheduler, and propagates subscriber cancellation. It exposes only the safe
 * {@link ValidatedIdentity} projection and deliberately has no raw-token cache.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ReactiveNeutralIdentityOAuthFilter {

    private static final int HTTP_UNAUTHORIZED = 401;
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final char SEPARATOR = Character.MIN_VALUE;

    private final IdentityValidator validator;
    private final IdentityPolicy policy;

    /**
     * Creates the neutral reactive adapter.
     *
     * @param validator provider-neutral validator
     * @param policy fixed tenant/connection-scoped validation policy
     */
    public ReactiveNeutralIdentityOAuthFilter(final IdentityValidator validator, final IdentityPolicy policy) {
        this.validator = Objects.requireNonNull(validator, "validator");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Authenticates one exchange without blocking or creating an outer bearer cache.
     *
     * @param exchange request/response exchange
     * @param chain authenticated continuation
     * @return completion of rejection or the downstream chain
     */
    public Mono<Void> filter(final AppbaseServiceExchange exchange, final ReactiveWebFilterChain chain) {
        final String rawToken = bearerToken(exchange.header(AUTHORIZATION_HEADER));
        if (rawToken == null) {
            exchange.status(HTTP_UNAUTHORIZED);
            return Mono.empty();
        }

        return Mono.defer(() -> validator.validate(new IdentityToken(rawToken), policy))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .onErrorReturn(Optional.empty())
                .flatMap(result -> continueOrReject(result, exchange, chain));
    }

    private static Mono<Void> continueOrReject(final Optional<ValidatedIdentity> result,
            final AppbaseServiceExchange exchange, final ReactiveWebFilterChain chain)
    {
        if (result.isEmpty()) {
            exchange.status(HTTP_UNAUTHORIZED);
            return Mono.empty();
        }
        exchange.attributes().put(NeutralIdentityOAuthFilter.VALIDATED_IDENTITY_ATTRIBUTE, result.get());
        return chain.filter(exchange);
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
}
