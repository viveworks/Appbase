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
import java.util.List;
import java.util.Objects;

/**
 * Sanitized durable audit event whose evidence references remain externally verifiable.
 *
 * @author Navaneeth Mysore G
 * @param generation erasure generation
 * @param eventType bounded event type
 * @param status lifecycle status
 * @param correlationId sanitized correlation identity
 * @param occurredAt event time
 * @param evidence sanitized evidence references
 * @param sanitizedReason non-sensitive reason
 * @since 2.0.0
 */
public record ErasureAuditEvent(
        ErasureGeneration generation,
        String eventType,
        ErasureStatus status,
        String correlationId,
        Instant occurredAt,
        List<ErasureEvidenceReference> evidence,
        String sanitizedReason)
{
    public ErasureAuditEvent {
        Objects.requireNonNull(generation, "generation");
        eventType = requireText(eventType, "eventType");
        Objects.requireNonNull(status, "status");
        correlationId = requireText(correlationId, "correlationId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        evidence = List.copyOf(Objects.requireNonNull(evidence, "evidence"));
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
