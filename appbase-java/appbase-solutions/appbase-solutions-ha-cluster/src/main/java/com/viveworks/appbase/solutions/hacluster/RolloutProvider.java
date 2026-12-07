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

/** A reconciler for one admitted {@link ServiceDescriptorSet} under one {@link ClusterPolicy}.
 * Real implementations target a native Kubernetes control plane; the N01 fake harness (Plan
 * acceptance criteria AC4/AC6/AC7, not yet implemented in this slice) targets a model of one
 * instead, so both can be proven against the same contract. Every {@link RolloutStatus} a
 * provider returns from {@code install}/{@code update} must satisfy
 * {@link RolloutStatus#isLegalAdvanceFrom(RolloutStatus)} relative to the status it replaces.
 * @author Navaneeth Mysore G
 */
public interface RolloutProvider {

    /** Installs the first, {@link RolloutState#PENDING} revision for an admitted set. Called at
     * most once per distinct {@link ServiceDescriptorSet} identity; a second call for the same
     * identity is caller error, not a provider concern.
     * @param services the admitted set
     * @param policy the admitted policy
     * @param revision the revision identity to install, with {@code generation == 0}
     * @return the resulting status, legally advancing from no prior status (i.e. {@code PENDING})
     */
    RolloutStatus install(ServiceDescriptorSet services, ClusterPolicy policy, RevisionId revision);

    /** Stages {@code candidate} as a health-gated successor to {@code current}.
     * @param services the admitted set for the candidate
     * @param policy the admitted policy for the candidate
     * @param current the status being succeeded; must be {@link RolloutState#STABLE}
     * @param candidate the candidate revision; {@code current.revision()} must
     *        {@link RevisionId#admitsAdvanceTo(RevisionId) admit an advance to} it
     * @return the resulting status, legally advancing from {@code current}
     */
    RolloutStatus update(ServiceDescriptorSet services, ClusterPolicy policy, RolloutStatus current, RevisionId candidate);
}
