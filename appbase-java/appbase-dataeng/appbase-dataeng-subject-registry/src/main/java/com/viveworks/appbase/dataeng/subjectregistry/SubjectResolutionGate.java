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

package com.viveworks.appbase.dataeng.subjectregistry;

import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

/**
 * Normalizes wrong-tenant, ambiguous, stale-alias, unauthorized, empty, and unavailable outcomes.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class SubjectResolutionGate {
    private SubjectResolutionGate() {
    }

    /**
     * Resolves one tenant-authorized raw identifier under a bounded, normalized failure surface.
     *
     * @param service resolution provider
     * @param tenantId authenticated tenant authority
     * @param rawIdentifier sensitive raw identifier
     * @param timeout maximum resolution duration
     * @return canonical subject or a uniform rejection
     */
    public static Mono<CanonicalSubjectRef> resolve(
            final SubjectResolutionService service,
            final String tenantId,
            final RawSubjectIdentifier rawIdentifier,
            final Duration timeout)
    {
        if (service == null || timeout == null || timeout.isNegative() || timeout.isZero()) {
            return Mono.error(new SubjectResolutionException());
        }
        return Mono.defer(() -> Objects.requireNonNull(service.resolve(tenantId, rawIdentifier)))
                .filter(subject -> tenantId != null && tenantId.equals(subject.tenantId()))
                .switchIfEmpty(Mono.error(new SubjectResolutionException()))
                .timeout(timeout)
                .onErrorMap(error -> error instanceof SubjectResolutionException ?
                        error : new SubjectResolutionException());
    }
}
