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

import java.time.Duration;
import java.util.Objects;

/**
 * Sanitized result of deterministic policy selection. It contains only a named configuration
 * reference and a one-way correlation fingerprint, never raw admission coordinates.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationPolicyDecision {

    /** Stable, non-sensitive denial dimensions. */
    public enum Denial {
        /** No tenant configuration exists. */
        TENANT,
        /** The target provider is not permitted. */
        PROVIDER,
        /** The target region is not permitted. */
        REGION,
        /** The processing purpose is not permitted. */
        PURPOSE,
        /** The requested term exceeds policy. */
        TERM,
        /** Cross-region placement lacks request or policy approval. */
        CROSS_REGION,
        /** The request was admitted. */
        NONE
    }

    private final boolean admitted;
    private final Denial denial;
    private final Duration effectiveTerm;
    private final String policyReference;
    private final String correlationReference;

    MaterializationPolicyDecision(
            final boolean admitted,
            final Denial denial,
            final Duration effectiveTerm,
            final String policyReference,
            final String correlationReference)
    {
        this.admitted = admitted;
        this.denial = Objects.requireNonNull(denial, "denial must not be null");
        this.effectiveTerm = Objects.requireNonNull(effectiveTerm, "effectiveTerm must not be null");
        this.policyReference = SafeIdentifiers.require(policyReference, "policyReference");
        this.correlationReference = SafeIdentifiers.require(correlationReference, "correlationReference");
        if (admitted != (denial == Denial.NONE)) {
            throw new IllegalArgumentException("admitted and denial must agree");
        }
    }

    /**
     * Returns whether policy admitted the request.
     *
     * @return whether policy admitted the request
     */
    public boolean isAdmitted() {
        return admitted;
    }

    /**
     * Returns the stable denial dimension.
     *
     * @return stable denial dimension, or {@link Denial#NONE}
     */
    public Denial getDenial() {
        return denial;
    }

    /**
     * Returns the policy-approved term.
     *
     * @return policy-approved term
     */
    public Duration getEffectiveTerm() {
        return effectiveTerm;
    }

    /**
     * Returns the non-secret configuration revision/name.
     *
     * @return non-secret configuration revision/name
     */
    public String getPolicyReference() {
        return policyReference;
    }

    /**
     * Returns the one-way correlation fingerprint of the complete admission coordinates.
     *
     * @return one-way correlation fingerprint of the complete admission coordinates
     */
    public String getCorrelationReference() {
        return correlationReference;
    }

    @Override
    public String toString() {
        return "MaterializationPolicyDecision{" +
                "admitted=" + admitted +
                ", denial=" + denial +
                ", effectiveTerm=" + effectiveTerm +
                ", policyReference='" + policyReference + '\'' +
                ", correlationReference='" + correlationReference + '\'' +
                '}';
    }
}
