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

/** Static topology and scaling policy for one {@link ServiceDescriptorSet}. This is a policy
 * <em>declaration</em> only: it is admission-checked for internal consistency against the
 * Spec's production default, but it does not itself observe or prove a real cluster's capacity --
 * that is the real-cluster acceptance the Plan defers to N04.
 * @author Navaneeth Mysore G
 * @param eligibleWorkerCount number of eligible worker nodes/hostnames declared available
 * @param failureDomainCount number of distinct failure domains (e.g. zones) those workers span
 * @param topologyMaxSkew required {@code maxSkew} for the hostname/zone topology spread constraint
 * @param topologyMinDomains required {@code minDomains} for the same constraint
 * @param minReplicas minimum HPA replica floor
 * @param maxReplicas maximum HPA replica ceiling
 * @param disruptionBudgetMinAvailable minimum replicas a disruption budget must keep available
 */
public record ClusterPolicy(
        int eligibleWorkerCount,
        int failureDomainCount,
        int topologyMaxSkew,
        int topologyMinDomains,
        int minReplicas,
        int maxReplicas,
        int disruptionBudgetMinAvailable)
{
    /** Production-default floors from the Spec: four eligible workers across at least three
     * failure domains, {@code maxSkew: 1}, {@code minDomains: 3}, and enough spare replicas to
     * preserve three schedulable replicas after a single worker loss. */
    public static final int PRODUCTION_MIN_WORKERS = 4;
    public static final int PRODUCTION_MIN_DOMAINS = 3;
    public static final int PRODUCTION_MAX_SKEW = 1;
    public static final int PRODUCTION_MIN_REPLICAS_AFTER_LOSS = 3;

    /** @return true if this policy satisfies the Spec's production default floors */
    public boolean satisfiesProductionDefault() {
        return eligibleWorkerCount >= PRODUCTION_MIN_WORKERS
                && failureDomainCount >= PRODUCTION_MIN_DOMAINS
                && topologyMaxSkew <= PRODUCTION_MAX_SKEW
                && topologyMinDomains >= PRODUCTION_MIN_DOMAINS
                && minReplicas >= PRODUCTION_MIN_REPLICAS_AFTER_LOSS
                && maxReplicas >= minReplicas
                && disruptionBudgetMinAvailable >= PRODUCTION_MIN_REPLICAS_AFTER_LOSS
                && disruptionBudgetMinAvailable <= minReplicas;
    }
}
