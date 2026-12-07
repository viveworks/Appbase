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

package com.viveworks.appbase.solutions.hacluster;

import java.util.Objects;
import java.util.Set;

/** Fail-closed admission for the contracts in this package. Every check here starts RED (a
 * corresponding test asserts rejection before any caller can rely on it) per the Plan's N01
 * acceptance criteria. This slice covers the service-set, policy and revision-fencing checks;
 * the exhaustive corpus for every listed AC2/AC13 case and the fake control-plane harness for
 * AC4/AC6/AC7 are tracked as remaining N01 work, not claimed as done by this class.
 * @author Navaneeth Mysore G
 */
public final class ClusterAdmission {

    private ClusterAdmission() {
    }

    /** Admits a {@link ServiceDescriptorSet} on its own, independent of any policy or revision.
     * @throws ClusterAdmissionException if the set has a duplicate name, an unknown dependency, a
     *         dependency cycle, a non-digest-pinned image, an inline-secret-like env value, or a
     *         service missing a liveness/readiness probe or resource requests/limits
     */
    public static void admitServiceSet(final ServiceDescriptorSet set) {
        Objects.requireNonNull(set, "set");
        set.firstDuplicateName().ifPresent(name -> {
            throw new ClusterAdmissionException(AdmissionFailureCode.DUPLICATE_SERVICE,
                    "duplicate service name: " + name);
        });
        set.firstUnknownDependency().ifPresent(name -> {
            throw new ClusterAdmissionException(AdmissionFailureCode.UNKNOWN_DEPENDENCY,
                    "unknown dependsOn reference: " + name);
        });
        set.firstCycleMember().ifPresent(name -> {
            throw new ClusterAdmissionException(AdmissionFailureCode.CYCLIC_DEPENDENCY,
                    "dependency cycle through: " + name);
        });
        for (final ServiceDescriptor service : set.services()) {
            if (service.hasMutableImage()) {
                throw new ClusterAdmissionException(AdmissionFailureCode.MUTABLE_IMAGE,
                        service.name() + ": image is not pinned to an immutable digest: " + service.image());
            }
            service.firstInlineSecretLikeKey().ifPresent(key -> {
                throw new ClusterAdmissionException(AdmissionFailureCode.INLINE_SECRET,
                        service.name() + ": env value for '" + key + "' looks like an inline credential");
            });
            if (!service.hasLivenessProbe() || !service.hasReadinessProbe()) {
                throw new ClusterAdmissionException(AdmissionFailureCode.MISSING_PROBE,
                        service.name() + ": missing liveness and/or readiness probe");
            }
            if (!service.hasResourceRequests() || !service.hasResourceLimits()) {
                throw new ClusterAdmissionException(AdmissionFailureCode.MISSING_RESOURCES,
                        service.name() + ": missing resource requests and/or limits");
            }
        }
    }

    /** Admits a {@link ClusterPolicy} against the Spec's production default.
     * @throws ClusterAdmissionException {@code UNSAFE_TOPOLOGY} if it fails
     *         {@link ClusterPolicy#satisfiesProductionDefault()}
     */
    public static void admitPolicy(final ClusterPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        if (!policy.satisfiesProductionDefault()) {
            throw new ClusterAdmissionException(AdmissionFailureCode.UNSAFE_TOPOLOGY,
                    "policy does not satisfy the production default: " + policy);
        }
    }

    /** Admits a {@link ClusterPolicy} against a target's reported {@link ClusterCapabilities}
     * before any rollout is attempted against it (Spec AC1/AC3 preflight).
     * @throws ClusterAdmissionException {@code UNAVAILABLE_CAPABILITY} if the policy declares an
     *         HPA range ({@code minReplicas != maxReplicas}) but the metrics API is not reported
     *         available; {@code CLOSED_SOURCE_DEPENDENCY} if the candidate declares a dependency
     *         the Spec's boundaries forbid
     */
    public static void admitCapabilityPreflight(final ClusterPolicy policy, final ClusterCapabilities capabilities) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(capabilities, "capabilities");
        if (capabilities.closedSourceDependencyDeclared()) {
            throw new ClusterAdmissionException(AdmissionFailureCode.CLOSED_SOURCE_DEPENDENCY,
                    "candidate declares a closed-source/appbase-paas dependency, forbidden by the Spec boundaries");
        }
        if (policy.minReplicas() != policy.maxReplicas() && !capabilities.metricsApiAvailable()) {
            throw new ClusterAdmissionException(AdmissionFailureCode.UNAVAILABLE_CAPABILITY,
                    "policy declares an HPA range [" + policy.minReplicas() + "," + policy.maxReplicas()
                            + "] but the metrics API is not reported available");
        }
    }

    /** Admits a revision advance from {@code previous} to {@code candidate}.
     * @param previous the currently stored revision
     * @param candidate the proposed next revision
     * @param priorRevisionIds every revision id this set has ever used, {@code previous}'s own
     *        id included
     * @throws ClusterAdmissionException {@code DUPLICATE_REVISION} if {@code candidate.id()} was
     *         already used; {@code GENERATION_ROLLBACK} if {@code candidate}'s generation does not
     *         strictly exceed {@code previous}'s; {@code STALE_DECISION_WRITE} if
     *         {@code candidate} does not spend {@code previous}'s current resourceVersion fence
     */
    public static void admitRevisionAdvance(
            final RevisionId previous, final RevisionId candidate, final Set<String> priorRevisionIds)
    {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(priorRevisionIds, "priorRevisionIds");
        if (priorRevisionIds.contains(candidate.id())) {
            throw new ClusterAdmissionException(AdmissionFailureCode.DUPLICATE_REVISION,
                    "revision id already used: " + candidate.id());
        }
        if (candidate.generation() <= previous.generation()) {
            throw new ClusterAdmissionException(AdmissionFailureCode.GENERATION_ROLLBACK,
                    "candidate generation " + candidate.generation()
                            + " does not exceed previous generation " + previous.generation());
        }
        if (candidate.resourceVersion() != previous.resourceVersion()) {
            throw new ClusterAdmissionException(AdmissionFailureCode.STALE_DECISION_WRITE,
                    "candidate resourceVersion " + candidate.resourceVersion()
                            + " does not match current fence " + previous.resourceVersion());
        }
    }

    /** Admits a {@link RolloutState} transition.
     * @throws ClusterAdmissionException {@code ILLEGAL_STATE_TRANSITION} if {@code from} cannot
     *         legally move to {@code to}
     */
    public static void admitStateTransition(final RolloutState from, final RolloutState to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (!from.canTransitionTo(to)) {
            throw new ClusterAdmissionException(AdmissionFailureCode.ILLEGAL_STATE_TRANSITION,
                    "illegal rollout state transition: " + from + " -> " + to);
        }
    }
}
