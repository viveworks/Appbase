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

package com.viveworks.appbase.dataeng.erasure;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

/**
 * Normalizes unauthorized, malformed, empty, unavailable, and timed-out verification outcomes.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class RequesterVerificationGate {
    private RequesterVerificationGate() {
    }

    /**
     * Verifies requester authority under a bounded, normalized failure surface.
     *
     * @param service verification provider
     * @param tenantId authenticated tenant authority
     * @param requestingPrincipal requesting principal
     * @param proofRef sanitized proof reference
     * @param timeout maximum verification duration
     * @return verified evidence or a uniform rejection
     */
    public static Mono<RequesterVerification> verify(
            final RequesterVerificationService service,
            final String tenantId,
            final String requestingPrincipal,
            final String proofRef,
            final Duration timeout)
    {
        if (service == null || timeout == null || timeout.isNegative() || timeout.isZero()) {
            return Mono.error(new ErasureAuthorizationException());
        }
        return Mono.defer(() -> Objects.requireNonNull(
                        service.verify(tenantId, requestingPrincipal, proofRef)))
                .switchIfEmpty(Mono.error(new ErasureAuthorizationException()))
                .timeout(timeout)
                .onErrorMap(error -> error instanceof ErasureAuthorizationException ?
                        error : new ErasureAuthorizationException());
    }
}
