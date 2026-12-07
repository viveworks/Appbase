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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Exercises the N01 fake control-plane harness against the Plan's AC4/AC6/AC7: first install
 * creates one stable revision, update creates exactly one candidate, status is monotonic per
 * generation, and no stale actor (replayed write, lease-losing actor, or drifted resource) can
 * change effective traffic.
 * @author Navaneeth Mysore G
 */
class FakeControlPlaneHarnessTest {

    private static final String PINNED_IMAGE = "registry.example.com/order-api@sha256:" + "a".repeat(64);

    private static ServiceDescriptorSet oneService() {
        return new ServiceDescriptorSet(List.of(
                new ServiceDescriptor("api", PINNED_IMAGE, Set.of(), true, true, true, true, Map.of())));
    }

    private static ClusterPolicy policy() {
        return new ClusterPolicy(4, 3, 1, 3, 3, 12, 3);
    }

    @Test
    void test_AC3135_24_first_install_creates_exactly_one_stable_revision() {
        final FakeControlPlane plane = new FakeControlPlane("tenant-a",
                FakeControlPlane.newBackingStore(), FakeControlPlane.newRevisionIdLedger());
        final RolloutStatus installed = plane.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));
        assertEquals(RolloutState.STABLE, installed.state());
        assertEquals(0, installed.revision().generation());
        assertEquals(installed, plane.observe());
    }

    @Test
    void test_AC3135_25_second_install_on_same_identity_rejected_not_double_applied() {
        final FakeControlPlane plane = new FakeControlPlane("tenant-a",
                FakeControlPlane.newBackingStore(), FakeControlPlane.newRevisionIdLedger());
        plane.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));
        assertThrows(IllegalStateException.class,
                () -> plane.install(oneService(), policy(), new RevisionId("rev-0-replay", 0, 0)));
    }

    @Test
    void test_AC3135_26_update_creates_exactly_one_candidate() {
        final FakeControlPlane plane = new FakeControlPlane("tenant-a",
                FakeControlPlane.newBackingStore(), FakeControlPlane.newRevisionIdLedger());
        final RolloutStatus stable = plane.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));
        final RolloutStatus candidate = plane.update(oneService(), policy(), stable, new RevisionId("rev-1", 1, 0));
        assertEquals(RolloutState.CANDIDATE, candidate.state());
        assertEquals(1, candidate.revision().generation());
        assertEquals(candidate, plane.observe());
    }

    @Test
    void test_AC3135_27_status_is_monotonic_per_generation_across_updates() {
        final FakeControlPlane plane = new FakeControlPlane("tenant-a",
                FakeControlPlane.newBackingStore(), FakeControlPlane.newRevisionIdLedger());
        final RolloutStatus stable = plane.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));
        final RolloutStatus candidate = plane.update(oneService(), policy(), stable, new RevisionId("rev-1", 1, 0));
        // promote the candidate to stable, then try to go to an older generation -- rejected.
        final RolloutStatus promoted = new RolloutStatus(candidate.revision(), RolloutState.STABLE, List.of());
        assertThrows(ClusterAdmissionException.class,
                () -> plane.update(oneService(), policy(), promoted, new RevisionId("rev-regressed", 0, 0)));
    }

    @Test
    void test_AC3135_28_replayed_stale_write_cannot_change_effective_traffic() {
        final FakeControlPlane plane = new FakeControlPlane("tenant-a",
                FakeControlPlane.newBackingStore(), FakeControlPlane.newRevisionIdLedger());
        final RolloutStatus stable = plane.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));
        plane.update(oneService(), policy(), stable, new RevisionId("rev-1", 1, 0));
        // a second actor replays the *same* stale `current` it originally read -- rejected, and
        // the live authoritative status (now at generation 1) is unchanged by the attempt.
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> plane.update(oneService(), policy(), stable, new RevisionId("rev-2", 2, 0)));
        assertEquals(AdmissionFailureCode.STALE_DECISION_WRITE, ex.code());
        assertEquals(1, plane.observe().revision().generation());
    }

    @Test
    void test_AC3135_29_lease_transfer_or_crash_restart_reattaches_to_live_state() {
        final Map<String, RolloutStatus> sharedStore = FakeControlPlane.newBackingStore();
        final Set<String> sharedLedger = FakeControlPlane.newRevisionIdLedger();
        final FakeControlPlane original = new FakeControlPlane("tenant-a", sharedStore, sharedLedger);
        final RolloutStatus stable = original.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));

        // a fresh harness instance over the same backing store models a lease transfer to a new
        // actor, or the original actor crashing and restarting -- either way, no special-cased
        // handoff: it just reattaches to exactly the live state.
        final FakeControlPlane successor = new FakeControlPlane("tenant-a", sharedStore, sharedLedger);
        assertEquals(stable, successor.observe());
        final RolloutStatus candidate = successor.update(oneService(), policy(), stable, new RevisionId("rev-1", 1, 0));
        assertEquals(candidate, original.observe());
    }

    @Test
    void test_AC3135_30_resource_drift_behind_the_harness_is_detected_not_overwritten() {
        final Map<String, RolloutStatus> sharedStore = FakeControlPlane.newBackingStore();
        final Set<String> sharedLedger = FakeControlPlane.newRevisionIdLedger();
        final FakeControlPlane plane = new FakeControlPlane("tenant-a", sharedStore, sharedLedger);
        final RolloutStatus stable = plane.install(oneService(), policy(), new RevisionId("rev-0", 0, 0));

        // something outside this harness's own writes mutates the backing store directly --
        // models drift (e.g. an external actor or a crash-recovery reconciler changing state
        // the harness doesn't yet know about).
        final RolloutStatus driftedAway = new RolloutStatus(new RevisionId("rev-0", 0, 9), RolloutState.STABLE, List.of());
        sharedStore.put("tenant-a", driftedAway);

        // a writer still holding the pre-drift `stable` view is rejected, not silently honored.
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> plane.update(oneService(), policy(), stable, new RevisionId("rev-1", 1, 9)));
        assertEquals(AdmissionFailureCode.STALE_DECISION_WRITE, ex.code());
        assertEquals(driftedAway, plane.observe());
    }
}
