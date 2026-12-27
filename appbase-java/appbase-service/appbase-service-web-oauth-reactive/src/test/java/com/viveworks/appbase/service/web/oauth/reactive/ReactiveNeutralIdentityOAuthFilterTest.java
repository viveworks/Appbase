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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationException;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationFailureReason;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import com.viveworks.appbase.service.exchange.AppbaseServiceExchange;
import com.viveworks.appbase.service.web.oauth.NeutralIdentityOAuthFilter;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** Focused contract for the opt-in neutral reactive path. */
class ReactiveNeutralIdentityOAuthFilterTest {

    private static final String RAW_TOKEN = "opaque-bearer";
    private static final IdentityPolicy POLICY = policy();

    private final IdentityValidator validator = mock(IdentityValidator.class);
    private final AppbaseServiceExchange exchange = mock(AppbaseServiceExchange.class);
    private final ReactiveWebFilterChain chain = mock(ReactiveWebFilterChain.class);

    @Test
    void rejectsAMissingBearerWithoutCallingTheNeutralValidator() {
        when(exchange.header("Authorization")).thenReturn(null);

        StepVerifier.create(filter().filter(exchange, chain)).verifyComplete();

        verify(exchange).status(401);
        verify(validator, never()).validate(any(), any());
        verify(chain, never()).filter(any());
    }

    @Test
    void composesNeutralValidationAndForwardsTheSafeIdentity() {
        final ValidatedIdentity identity = new ValidatedIdentity("subject", Map.of("role", "reader"));
        final Map<String, Object> attributes = new HashMap<>();
        when(exchange.header("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(exchange.attributes()).thenReturn(attributes);
        when(validator.validate(any(), eq(POLICY))).thenReturn(Mono.just(identity));
        when(chain.filter(exchange)).thenReturn(Mono.empty());

        StepVerifier.create(filter().filter(exchange, chain)).verifyComplete();

        assertEquals(identity, attributes.get(NeutralIdentityOAuthFilter.VALIDATED_IDENTITY_ATTRIBUTE));
        verify(validator).validate(any(), eq(POLICY));
        verify(chain).filter(exchange);
    }

    @Test
    void failsClosedWithoutInvokingTheChain() {
        when(exchange.header("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(validator.validate(any(), eq(POLICY))).thenReturn(Mono.error(
                IdentityValidationException.forReason(IdentityValidationFailureReason.INVALID_SIGNATURE)));

        StepVerifier.create(filter().filter(exchange, chain)).verifyComplete();

        verify(exchange).status(401);
        verify(chain, never()).filter(any());
    }

    @Test
    void propagatesCancellationToNeutralValidation() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        when(exchange.header("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(validator.validate(any(), eq(POLICY)))
                .thenReturn(Mono.<ValidatedIdentity>never().doOnCancel(() -> cancelled.set(true)));

        StepVerifier.create(filter().filter(exchange, chain)).thenCancel().verify();

        assertTrue(cancelled.get(), "cancellation must reach the neutral validator");
        verify(chain, never()).filter(any());
    }

    @Test
    void doesNotMaskADownstreamFailure() {
        final RuntimeException downstream = new RuntimeException("downstream");
        when(exchange.header("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(exchange.attributes()).thenReturn(new HashMap<>());
        when(validator.validate(any(), eq(POLICY)))
                .thenReturn(Mono.just(new ValidatedIdentity("subject", Map.of())));
        when(chain.filter(exchange)).thenReturn(Mono.error(downstream));

        StepVerifier.create(filter().filter(exchange, chain))
                .verifyErrorMatches(error -> error == downstream);
    }

    private ReactiveNeutralIdentityOAuthFilter filter() {
        return new ReactiveNeutralIdentityOAuthFilter(validator, POLICY);
    }

    private static IdentityPolicy policy() {
        return new IdentityPolicy("tenant", "connection", "https://issuer.example", "audience",
                Set.of("RS256"), URI.create("https://issuer.example/jwks"), Duration.ofMinutes(5),
                Duration.ofMinutes(1), "JWT", Duration.ofSeconds(30), Duration.ofHours(1), Set.of("role"));
    }
}
