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

/** One observed condition of a {@link RolloutStatus}, attributed to the generation that produced
 * it so a stale observer can be told its view is behind.
 * @author Navaneeth Mysore G
 * @param type stable condition type, e.g. {@code "HealthGate"} or {@code "TopologyAdmitted"}
 * @param healthy whether the condition currently holds
 * @param reason stable, machine-readable reason code
 * @param observedGeneration the generation this condition was computed against
 */
public record RolloutCondition(String type, boolean healthy, String reason, long observedGeneration) {

    public RolloutCondition {
        type = ServiceDescriptor.requireText(type, "type");
        reason = ServiceDescriptor.requireText(reason, "reason");
        if (observedGeneration < 0) {
            throw new IllegalArgumentException("observedGeneration must not be negative");
        }
    }
}
