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

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable subject registry discovery result as of one erasure generation.
 *
 * @author Navaneeth Mysore G
 * @param generation snapshot generation
 * @param capturedAt durable snapshot time
 * @param locations complete registered location set
 * @param aliasHistory alias history visible at the generation
 * @since 2.0.0
 */
public record SubjectRegistrySnapshot(
        ErasureGeneration generation,
        Instant capturedAt,
        List<SubjectLocationRegistration> locations,
        List<AliasHistoryEntry> aliasHistory)
{
    public SubjectRegistrySnapshot {
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(capturedAt, "capturedAt");
        locations = List.copyOf(Objects.requireNonNull(locations, "locations"));
        aliasHistory = List.copyOf(Objects.requireNonNull(aliasHistory, "aliasHistory"));
        if (locations.stream().anyMatch(location -> !generation.equals(location.generation()))) {
            throw new IllegalArgumentException("snapshot contains a location from another generation");
        }
        if (aliasHistory.stream().anyMatch(entry -> entry.generation().value() > generation.value() ||
                !entry.subject().equals(generation.subject())))
        {
            throw new IllegalArgumentException("snapshot contains foreign or future alias history");
        }
    }
}
