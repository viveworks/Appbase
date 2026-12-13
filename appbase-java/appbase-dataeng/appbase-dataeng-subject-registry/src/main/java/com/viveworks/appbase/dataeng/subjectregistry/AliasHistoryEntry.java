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
import java.util.Objects;

/**
 * Generation-fenced alias merge/split history entry.
 *
 * @author Navaneeth Mysore G
 * @param alias opaque tenant-bound alias
 * @param subject canonical subject effective after the operation
 * @param operation history operation
 * @param generation generation at which the operation was recorded
 * @param recordedAt durable record time
 * @since 2.0.0
 */
public record AliasHistoryEntry(
        SubjectAlias alias,
        CanonicalSubjectRef subject,
        AliasOperation operation,
        ErasureGeneration generation,
        Instant recordedAt)
{
    public AliasHistoryEntry {
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(recordedAt, "recordedAt");
        if (!alias.tenantId().equals(subject.tenantId()) || !subject.equals(generation.subject())) {
            throw new IllegalArgumentException("alias history must remain within one tenant and subject");
        }
    }
}
