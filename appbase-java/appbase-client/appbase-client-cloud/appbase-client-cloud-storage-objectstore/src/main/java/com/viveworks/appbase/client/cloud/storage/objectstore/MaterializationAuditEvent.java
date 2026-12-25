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

package com.viveworks.appbase.client.cloud.storage.objectstore;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.time.Instant;
import java.util.Objects;

/**
 * Durable sanitized materialization audit record. It deliberately carries no credential, provider
 * URI, tenant/source identity, version, consent reference, object key, or raw failure.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationAuditEvent {

    /** Stable lifecycle outcomes suitable for durable audit storage. */
    public enum Kind {
        /** Policy admitted the request. */
        ADMIT,
        /** Policy denied the request. */
        DENY,
        /** Another live owner conflicts with the operation. */
        CONFLICT,
        /** The referenced lease is expired or stale. */
        EXPIRED_STALE,
        /** Cleanup absence is not yet proved. */
        CLEANUP_PENDING,
        /** A mutation outcome remains ambiguous. */
        OUTCOME_UNKNOWN
    }

    private final Kind kind;
    private final String correlationReference;
    private final MaterializationPolicyDecision.Denial denial;
    private final Instant occurredAt;

    /**
     * Creates one sanitized durable event.
     *
     * @param kind lifecycle outcome
     * @param correlationReference approved one-way correlation fingerprint
     * @param denial stable denial dimension, or NONE
     * @param occurredAt event time
     */
    public MaterializationAuditEvent(
            final Kind kind,
            final String correlationReference,
            final MaterializationPolicyDecision.Denial denial,
            final Instant occurredAt)
    {
        this.kind = Objects.requireNonNull(kind, "kind must not be null");
        this.correlationReference = SafeIdentifiers.require(
                correlationReference, "correlationReference");
        this.denial = Objects.requireNonNull(denial, "denial must not be null");
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        if ((kind == Kind.DENY) != (denial != MaterializationPolicyDecision.Denial.NONE)) {
            throw new IllegalArgumentException("only DENY events carry a denial dimension");
        }
    }

    /**
     * Returns the stable lifecycle outcome.
     *
     * @return stable lifecycle outcome
     */
    public Kind getKind() {
        return kind;
    }

    /**
     * Returns the approved one-way correlation fingerprint.
     *
     * @return approved one-way correlation fingerprint
     */
    public String getCorrelationReference() {
        return correlationReference;
    }

    /**
     * Returns the stable denial dimension.
     *
     * @return stable denial dimension, or NONE
     */
    public MaterializationPolicyDecision.Denial getDenial() {
        return denial;
    }

    /**
     * Returns the event time.
     *
     * @return event time
     */
    public Instant getOccurredAt() {
        return occurredAt;
    }

    @Override
    public String toString() {
        return "MaterializationAuditEvent{" +
                "kind=" + kind +
                ", correlationReference='" + correlationReference + '\'' +
                ", denial=" + denial +
                ", occurredAt=" + occurredAt +
                '}';
    }
}
