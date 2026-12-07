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

/** What a target cluster actually reports before a {@link ClusterPolicy} is admitted against it.
 * This is a caller-supplied preflight report, not a live cluster probe: this module renders and
 * validates policy, it does not itself talk to a Kubernetes API (Boundaries, Spec §HA Cluster).
 * @author Navaneeth Mysore G
 * @param metricsApiAvailable whether the metrics API an HPA range would rely on is reported
 *        present; required whenever {@link ClusterPolicy#minReplicas()} and
 *        {@link ClusterPolicy#maxReplicas()} differ
 * @param meshApiAvailable whether a service-mesh capability is reported present; this module
 *        does not itself detect mesh presence (that is Microservices §4.10 {@code MeshAwareness}
 *        -- see Boundaries), it only records the preflight result for admission
 * @param closedSourceDependencyDeclared whether the candidate set declares a dependency the Spec
 *        forbids (no {@code appbase-paas} dependency, no closed-source platform credential)
 */
public record ClusterCapabilities(
        boolean metricsApiAvailable, boolean meshApiAvailable, boolean closedSourceDependencyDeclared)
{
}
