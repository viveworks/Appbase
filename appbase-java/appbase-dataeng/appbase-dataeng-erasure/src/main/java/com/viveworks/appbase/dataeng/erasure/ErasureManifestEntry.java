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
import com.viveworks.appbase.dataeng.subjectregistry.ErasureMechanism;
import com.viveworks.appbase.dataeng.subjectregistry.LocationClass;

import java.time.Instant;
import java.util.Objects;

/**
 * Snapshot-bound evidence state for one subject-identifiable location.
 *
 * @author Navaneeth Mysore G
 * @param generation fenced subject generation
 * @param locationRef registered subject-identifiable location
 * @param locationClass storage or propagation class
 * @param mechanism assigned erasure mechanism
 * @param providerEvidence sanitized provider evidence reference
 * @param earliestEffectiveAt earliest truthful effectiveness time
 * @param actualEffectiveAt observed effectiveness time
 * @param state current manifest entry state
 * @param sanitizedReason non-sensitive state reason
 * @since 2.0.0
 */
public record ErasureManifestEntry(
        ErasureGeneration generation,
        String locationRef,
        LocationClass locationClass,
        ErasureMechanism mechanism,
        ErasureEvidenceReference providerEvidence,
        Instant earliestEffectiveAt,
        Instant actualEffectiveAt,
        ManifestEntryState state,
        String sanitizedReason)
{
    public ErasureManifestEntry {
        Objects.requireNonNull(generation, "generation");
        locationRef = requireText(locationRef, "locationRef");
        Objects.requireNonNull(locationClass, "locationClass");
        Objects.requireNonNull(mechanism, "mechanism");
        Objects.requireNonNull(state, "state");
        if (state == ManifestEntryState.EFFECTIVE && actualEffectiveAt == null) {
            throw new IllegalArgumentException("effective entries require actualEffectiveAt");
        }
        if (state == ManifestEntryState.EFFECTIVE &&
                (providerEvidence == null || !providerEvidence.authenticated()))
        {
            throw new IllegalArgumentException("effective entries require authenticated evidence");
        }
        if (actualEffectiveAt != null && earliestEffectiveAt != null &&
                actualEffectiveAt.isBefore(earliestEffectiveAt))
        {
            throw new IllegalArgumentException("actualEffectiveAt cannot precede earliestEffectiveAt");
        }
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
