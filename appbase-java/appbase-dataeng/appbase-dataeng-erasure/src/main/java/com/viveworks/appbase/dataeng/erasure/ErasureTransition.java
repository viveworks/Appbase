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

import com.viveworks.appbase.dataeng.subjectregistry.ErasureGeneration;

import java.time.Instant;
import java.util.Objects;

/**
 * One durable, expected-state and claim-fenced lifecycle transition.
 *
 * @author Navaneeth Mysore G
 * @param generation erasure generation
 * @param expectedStatus durable expected status
 * @param nextStatus requested next status
 * @param fencingToken active claim token
 * @param transitionedAt transition time
 * @param sanitizedReason non-sensitive reason
 * @since 2.0.0
 */
public record ErasureTransition(
        ErasureGeneration generation,
        ErasureStatus expectedStatus,
        ErasureStatus nextStatus,
        long fencingToken,
        Instant transitionedAt,
        String sanitizedReason)
{
    public ErasureTransition {
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(nextStatus, "nextStatus");
        Objects.requireNonNull(transitionedAt, "transitionedAt");
        if (fencingToken < 1 || !expectedStatus.canTransitionTo(nextStatus)) {
            throw new IllegalArgumentException("invalid or unfenced erasure transition");
        }
    }
}
