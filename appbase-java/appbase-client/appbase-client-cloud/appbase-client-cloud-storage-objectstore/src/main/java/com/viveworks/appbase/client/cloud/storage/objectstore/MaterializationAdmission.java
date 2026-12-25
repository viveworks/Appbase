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

import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.Objects;

/**
 * Binds deterministic policy selection to durable sanitized audit acceptance. An admission is not
 * returned, and a denial is not surfaced, until its audit event has been durably accepted.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MaterializationAdmission {

    private final MaterializationPolicy policy;
    private final MaterializationAuditSink auditSink;
    private final Clock clock;

    /**
     * Creates an admission boundary using the system UTC clock.
     *
     * @param policy deterministic policy port
     * @param auditSink durable sanitized audit sink
     */
    public MaterializationAdmission(
            final MaterializationPolicy policy, final MaterializationAuditSink auditSink)
    {
        this(policy, auditSink, Clock.systemUTC());
    }

    /**
     * Creates an admission boundary with an explicit clock.
     *
     * @param policy deterministic policy port
     * @param auditSink durable sanitized audit sink
     * @param clock event clock
     */
    public MaterializationAdmission(
            final MaterializationPolicy policy,
            final MaterializationAuditSink auditSink,
            final Clock clock)
    {
        this.policy = Objects.requireNonNull(policy, "policy must not be null");
        this.auditSink = Objects.requireNonNull(auditSink, "auditSink must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Evaluates and durably audits one request, failing with a sanitized authorization error when
     * denied.
     *
     * @param request source-versioned admission input
     * @return admitted policy decision after durable audit acceptance
     */
    public Mono<MaterializationPolicyDecision> admit(final MaterializationRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        return Mono.defer(() -> {
            final MaterializationPolicyDecision decision = policy.decide(request);
            final MaterializationAuditEvent.Kind kind = decision.isAdmitted()
                    ? MaterializationAuditEvent.Kind.ADMIT
                    : MaterializationAuditEvent.Kind.DENY;
            final MaterializationAuditEvent event = new MaterializationAuditEvent(
                    kind,
                    decision.getCorrelationReference(),
                    decision.getDenial(),
                    clock.instant());
            final Mono<MaterializationPolicyDecision> result = decision.isAdmitted()
                    ? Mono.just(decision)
                    : Mono.error(MaterializationLeaseException.unauthorized());
            return auditSink.append(event).then(result);
        });
    }

    /**
     * Durably records a later sanitized lease lifecycle outcome using an admitted decision's
     * approved correlation form.
     *
     * @param kind conflict, stale, cleanup-pending, or outcome-unknown outcome
     * @param decision prior admitted decision
     * @return completion only after durable acceptance
     */
    public Mono<Void> record(
            final MaterializationAuditEvent.Kind kind,
            final MaterializationPolicyDecision decision)
    {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(decision, "decision must not be null");
        if (!decision.isAdmitted() || kind == MaterializationAuditEvent.Kind.ADMIT ||
                kind == MaterializationAuditEvent.Kind.DENY)
        {
            return Mono.error(new IllegalArgumentException(
                    "later outcomes require an admitted decision and a non-admission kind"));
        }
        return auditSink.append(new MaterializationAuditEvent(
                kind,
                decision.getCorrelationReference(),
                MaterializationPolicyDecision.Denial.NONE,
                clock.instant()));
    }
}
