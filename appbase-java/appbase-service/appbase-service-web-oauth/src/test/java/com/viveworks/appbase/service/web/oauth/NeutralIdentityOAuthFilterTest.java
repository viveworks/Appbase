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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationException;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationFailureReason;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

/** Focused contract for the opt-in neutral servlet path. */
class NeutralIdentityOAuthFilterTest {

    private static final String RAW_TOKEN = "opaque-bearer";
    private static final IdentityPolicy POLICY = policy();

    private final IdentityValidator validator = mock(IdentityValidator.class);
    private final FilterChain chain = mock(FilterChain.class);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);

    @Test
    void rejectsAMissingBearerWithoutCallingTheNeutralValidator() throws Exception {
        when(request.getHeader("Authorization")).thenReturn(null);

        filter(Duration.ofSeconds(1)).doFilter(request, response, chain);

        verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
        verify(validator, never()).validate(any(), any());
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void forwardsOnlyTheSafeIdentityWithTheExactPolicy() throws Exception {
        final ValidatedIdentity identity = new ValidatedIdentity("subject", Map.of("role", "reader"));
        when(request.getHeader("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(validator.validate(any(), eq(POLICY))).thenReturn(Mono.just(identity));

        filter(Duration.ofSeconds(1)).doFilter(request, response, chain);

        final ArgumentCaptor<IdentityToken> token = ArgumentCaptor.forClass(IdentityToken.class);
        verify(validator).validate(token.capture(), eq(POLICY));
        token.getValue().useBearer(value -> {
            assertEquals(RAW_TOKEN, value);
            return null;
        });
        verify(request).setAttribute(NeutralIdentityOAuthFilter.VALIDATED_IDENTITY_ATTRIBUTE, identity);
        verify(request, never()).setAttribute(eq(OAuthFilter.VALIDATED_TOKEN_ATTRIBUTE), any());
        verify(chain).doFilter(request, response);
    }

    @Test
    void failsClosedForValidationFailure() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(validator.validate(any(), eq(POLICY))).thenReturn(Mono.error(
                IdentityValidationException.forReason(IdentityValidationFailureReason.INVALID_SIGNATURE)));

        filter(Duration.ofSeconds(1)).doFilter(request, response, chain);

        verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void boundsTheServletWaitAndCancelsTheNeutralSubscription() throws Exception {
        final AtomicBoolean cancelled = new AtomicBoolean();
        when(request.getHeader("Authorization")).thenReturn("Bearer " + RAW_TOKEN);
        when(validator.validate(any(), eq(POLICY)))
                .thenReturn(Mono.<ValidatedIdentity>never().doOnCancel(() -> cancelled.set(true)));

        filter(Duration.ofMillis(10)).doFilter(request, response, chain);

        assertTrue(cancelled.get(), "timeout must cancel the neutral validation subscription");
        verify(response).sendError(HttpServletResponse.SC_UNAUTHORIZED);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void requiresAnExplicitPositiveTimeout() {
        assertThrows(IllegalArgumentException.class, () -> filter(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> filter(Duration.ofSeconds(-1)));
    }

    private NeutralIdentityOAuthFilter filter(final Duration timeout) {
        return new NeutralIdentityOAuthFilter(validator, POLICY, timeout);
    }

    private static IdentityPolicy policy() {
        return new IdentityPolicy("tenant", "connection", "https://issuer.example", "audience",
                Set.of("RS256"), URI.create("https://issuer.example/jwks"), Duration.ofMinutes(5),
                Duration.ofMinutes(1), "JWT", Duration.ofSeconds(30), Duration.ofHours(1), Set.of("role"));
    }
}
