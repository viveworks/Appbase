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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClusterAdmissionTest {

    private static final String PINNED_IMAGE =
            "registry.example.com/order-api@sha256:" + "a".repeat(64);

    private static ServiceDescriptor service(final String name, final Set<String> dependsOn) {
        return new ServiceDescriptor(name, PINNED_IMAGE, dependsOn, true, true, true, true, Map.of());
    }

    private static ClusterPolicy productionPolicy() {
        return new ClusterPolicy(4, 3, 1, 3, 3, 12, 3);
    }

    @Test
    void test_AC3135_1_clean_service_set_admits() {
        final ServiceDescriptorSet set = new ServiceDescriptorSet(
                List.of(service("api", Set.of()), service("worker", Set.of("api"))));
        ClusterAdmission.admitServiceSet(set);
    }

    @Test
    void test_AC3135_2_duplicate_service_name_rejected() {
        final ServiceDescriptorSet set = new ServiceDescriptorSet(
                List.of(service("api", Set.of()), service("api", Set.of())));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.DUPLICATE_SERVICE, ex.code());
    }

    @Test
    void test_AC3135_3_unknown_dependency_rejected() {
        final ServiceDescriptorSet set = new ServiceDescriptorSet(
                List.of(service("api", Set.of("missing"))));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.UNKNOWN_DEPENDENCY, ex.code());
    }

    @Test
    void test_AC3135_4_cyclic_dependency_rejected() {
        final ServiceDescriptorSet set = new ServiceDescriptorSet(
                List.of(service("api", Set.of("worker")), service("worker", Set.of("api"))));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.CYCLIC_DEPENDENCY, ex.code());
    }

    @Test
    void test_AC3135_5_mutable_image_rejected() {
        final ServiceDescriptor mutable =
                new ServiceDescriptor("api", "registry.example.com/order-api:latest", Set.of(),
                        true, true, true, true, Map.of());
        final ServiceDescriptorSet set = new ServiceDescriptorSet(List.of(mutable));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.MUTABLE_IMAGE, ex.code());
    }

    @Test
    void test_AC3135_6_inline_secret_rejected() {
        final ServiceDescriptor leaky = new ServiceDescriptor("api", PINNED_IMAGE, Set.of(),
                true, true, true, true, Map.of("DB_DSN", "password=super-secret"));
        final ServiceDescriptorSet set = new ServiceDescriptorSet(List.of(leaky));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.INLINE_SECRET, ex.code());
    }

    @Test
    void test_AC3135_7_missing_probe_rejected() {
        final ServiceDescriptor noProbes = new ServiceDescriptor("api", PINNED_IMAGE, Set.of(),
                false, true, true, true, Map.of());
        final ServiceDescriptorSet set = new ServiceDescriptorSet(List.of(noProbes));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.MISSING_PROBE, ex.code());
    }

    @Test
    void test_AC3135_8_missing_resources_rejected() {
        final ServiceDescriptor noLimits = new ServiceDescriptor("api", PINNED_IMAGE, Set.of(),
                true, true, true, false, Map.of());
        final ServiceDescriptorSet set = new ServiceDescriptorSet(List.of(noLimits));
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitServiceSet(set));
        assertEquals(AdmissionFailureCode.MISSING_RESOURCES, ex.code());
    }

    @Test
    void test_AC3135_9_production_default_policy_admits() {
        ClusterAdmission.admitPolicy(productionPolicy());
    }

    @Test
    void test_AC3135_10_unsafe_topology_rejected_below_production_floor() {
        final ClusterPolicy tooFewWorkers = new ClusterPolicy(3, 3, 1, 3, 3, 12, 3);
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitPolicy(tooFewWorkers));
        assertEquals(AdmissionFailureCode.UNSAFE_TOPOLOGY, ex.code());
    }

    @Test
    void test_AC3135_11a_capability_preflight_admits_clean_report() {
        ClusterAdmission.admitCapabilityPreflight(productionPolicy(),
                new ClusterCapabilities(true, true, false));
    }

    @Test
    void test_AC3135_11b_capability_preflight_rejects_missing_metrics_api_for_hpa_range() {
        final ClusterCapabilities noMetrics = new ClusterCapabilities(false, true, false);
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitCapabilityPreflight(productionPolicy(), noMetrics));
        assertEquals(AdmissionFailureCode.UNAVAILABLE_CAPABILITY, ex.code());
    }

    @Test
    void test_AC3135_11c_capability_preflight_admits_missing_metrics_api_when_replicas_fixed() {
        final ClusterPolicy fixedReplicas = new ClusterPolicy(4, 3, 1, 3, 3, 3, 3);
        ClusterAdmission.admitCapabilityPreflight(fixedReplicas, new ClusterCapabilities(false, true, false));
    }

    @Test
    void test_AC3135_11d_capability_preflight_rejects_closed_source_dependency() {
        final ClusterCapabilities closedSource = new ClusterCapabilities(true, true, true);
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitCapabilityPreflight(productionPolicy(), closedSource));
        assertEquals(AdmissionFailureCode.CLOSED_SOURCE_DEPENDENCY, ex.code());
    }

    @Test
    void test_AC3135_11_first_install_generation_zero_admits() {
        final RevisionId initial = new RevisionId("rev-0", 0, 0);
        final RevisionId firstReal = new RevisionId("rev-1", 1, 0);
        ClusterAdmission.admitRevisionAdvance(initial, firstReal, Set.of(initial.id()));
    }

    @Test
    void test_AC3135_12_generation_rollback_rejected() {
        final RevisionId current = new RevisionId("rev-5", 5, 7);
        final RevisionId stale = new RevisionId("rev-stale", 5, 7);
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitRevisionAdvance(current, stale, Set.of(current.id())));
        assertEquals(AdmissionFailureCode.GENERATION_ROLLBACK, ex.code());
    }

    @Test
    void test_AC3135_13_stale_decision_write_rejected_on_resourceVersion_mismatch() {
        final RevisionId current = new RevisionId("rev-5", 5, 7);
        final RevisionId candidate = new RevisionId("rev-6", 6, 4);
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitRevisionAdvance(current, candidate, Set.of(current.id())));
        assertEquals(AdmissionFailureCode.STALE_DECISION_WRITE, ex.code());
    }

    @Test
    void test_AC3135_14_duplicate_revision_id_rejected() {
        final RevisionId current = new RevisionId("rev-5", 5, 7);
        final RevisionId reused = new RevisionId("rev-3", 6, 7);
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitRevisionAdvance(current, reused, Set.of("rev-3", current.id())));
        assertEquals(AdmissionFailureCode.DUPLICATE_REVISION, ex.code());
    }

    @Test
    void test_AC3135_15_illegal_state_transition_rejected_failed_is_terminal() {
        final ClusterAdmissionException ex = assertThrows(ClusterAdmissionException.class,
                () -> ClusterAdmission.admitStateTransition(RolloutState.FAILED, RolloutState.STABLE));
        assertEquals(AdmissionFailureCode.ILLEGAL_STATE_TRANSITION, ex.code());
    }

    @Test
    void test_AC3135_16_legal_state_transitions_admit() {
        ClusterAdmission.admitStateTransition(RolloutState.PENDING, RolloutState.STABLE);
        ClusterAdmission.admitStateTransition(RolloutState.STABLE, RolloutState.CANDIDATE);
        ClusterAdmission.admitStateTransition(RolloutState.CANDIDATE, RolloutState.ROLLING_BACK);
        ClusterAdmission.admitStateTransition(RolloutState.ROLLING_BACK, RolloutState.STABLE);
    }

    @Test
    void test_AC3135_17_rollout_status_rejects_non_monotonic_generation() {
        final RolloutStatus stable = new RolloutStatus(
                new RevisionId("rev-5", 5, 7), RolloutState.STABLE, List.of());
        final RolloutStatus regressed = new RolloutStatus(
                new RevisionId("rev-4", 4, 7), RolloutState.STABLE, List.of());
        assertFalse(regressed.isLegalAdvanceFrom(stable));
    }

    @Test
    void test_AC3135_18_rollout_status_admits_legal_candidate_advance() {
        final RolloutStatus stable = new RolloutStatus(
                new RevisionId("rev-5", 5, 7), RolloutState.STABLE, List.of());
        final RolloutStatus candidate = new RolloutStatus(
                new RevisionId("rev-6", 6, 8), RolloutState.CANDIDATE,
                List.of(new RolloutCondition("HealthGate", true, "Probing", 6)));
        assertTrue(candidate.isLegalAdvanceFrom(stable));
    }

    @Test
    void test_AC3135_19_rollout_status_rejects_stale_condition_generation() {
        final RolloutStatus stable = new RolloutStatus(
                new RevisionId("rev-5", 5, 7), RolloutState.STABLE, List.of());
        final RolloutStatus candidateWithStaleCondition = new RolloutStatus(
                new RevisionId("rev-6", 6, 8), RolloutState.CANDIDATE,
                List.of(new RolloutCondition("HealthGate", true, "Probing", 4)));
        assertFalse(candidateWithStaleCondition.isLegalAdvanceFrom(stable));
    }
}
