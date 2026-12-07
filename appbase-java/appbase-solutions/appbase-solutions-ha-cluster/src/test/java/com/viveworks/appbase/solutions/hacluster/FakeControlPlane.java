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

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** A fake, in-memory {@link RolloutProvider} that models watch replay, optimistic conflicts,
 * lease transfer (a second actor taking over with the same backing store) and process crash
 * (a fresh instance reattaching to the same backing store), without talking to a real cluster.
 * This is the N01 harness the Plan requires: necessary but not sufficient for real-cluster
 * acceptance, which N04 proves separately against an actual Kubernetes control plane.
 * @author Navaneeth Mysore G
 */
final class FakeControlPlane implements RolloutProvider {

    private final String identity;
    private final Map<String, RolloutStatus> backingStore;
    private final Set<String> priorRevisionIds;

    /** Two harness instances sharing the same {@code backingStore}/{@code priorRevisionIds}
     * simulate a lease transfer or a process crash and restart: the second instance reattaches
     * to exactly the state the first left behind, with no special-cased handoff. */
    FakeControlPlane(final String identity, final Map<String, RolloutStatus> backingStore,
            final Set<String> priorRevisionIds)
    {
        this.identity = ServiceDescriptor.requireText(identity, "identity");
        this.backingStore = Objects.requireNonNull(backingStore, "backingStore");
        this.priorRevisionIds = Objects.requireNonNull(priorRevisionIds, "priorRevisionIds");
    }

    static Map<String, RolloutStatus> newBackingStore() {
        return new ConcurrentHashMap<>();
    }

    static Set<String> newRevisionIdLedger() {
        return ConcurrentHashMap.newKeySet();
    }

    /** @return the authoritative status for this harness's identity, or {@code null} if nothing
     *  has been installed yet -- a watch observer's view of the world. */
    RolloutStatus observe() {
        return backingStore.get(identity);
    }

    @Override
    public RolloutStatus install(final ServiceDescriptorSet services, final ClusterPolicy policy,
            final RevisionId revision)
    {
        ClusterAdmission.admitServiceSet(services);
        ClusterAdmission.admitPolicy(policy);
        if (revision.generation() != 0) {
            throw new ClusterAdmissionException(AdmissionFailureCode.GENERATION_ROLLBACK,
                    "install must use generation 0, got " + revision.generation());
        }
        final RolloutStatus installed = new RolloutStatus(revision, RolloutState.STABLE, List.of());
        final RolloutStatus raced = backingStore.putIfAbsent(identity, installed);
        if (raced != null) {
            throw new IllegalStateException(identity + " is already installed at revision " + raced.revision());
        }
        priorRevisionIds.add(revision.id());
        return installed;
    }

    @Override
    public RolloutStatus update(final ServiceDescriptorSet services, final ClusterPolicy policy,
            final RolloutStatus current, final RevisionId candidate)
    {
        ClusterAdmission.admitServiceSet(services);
        ClusterAdmission.admitPolicy(policy);

        final RolloutStatus[] result = new RolloutStatus[1];
        backingStore.compute(identity, (key, actual) -> {
            if (actual == null) {
                throw new IllegalStateException(identity + " is not installed");
            }
            // The caller's `current` must match the live authoritative status exactly -- a stale
            // watch (replay, a drifted/overwritten resource, or a second actor holding an older
            // lease) never gets to change effective traffic, even if its own revision math would
            // otherwise look self-consistent.
            if (!actual.revision().equals(current.revision())) {
                throw new ClusterAdmissionException(AdmissionFailureCode.STALE_DECISION_WRITE,
                        "caller's view of " + identity + " (" + current.revision()
                                + ") is stale; live authoritative revision is " + actual.revision());
            }
            ClusterAdmission.admitRevisionAdvance(actual.revision(), candidate, priorRevisionIds);
            final RolloutStatus next = new RolloutStatus(candidate, RolloutState.CANDIDATE,
                    List.of(new RolloutCondition("HealthGate", true, "Staged", candidate.generation())));
            if (!next.isLegalAdvanceFrom(actual)) {
                throw new ClusterAdmissionException(AdmissionFailureCode.ILLEGAL_STATE_TRANSITION,
                        "computed successor does not legally advance from " + actual);
            }
            priorRevisionIds.add(candidate.id());
            result[0] = next;
            return next;
        });
        return result[0];
    }
}
