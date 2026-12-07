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

/** An optimistic-concurrency fence for one candidate or stable revision of a
 * {@link ServiceDescriptorSet} rollout.
 * @author Navaneeth Mysore G
 * @param id stable, set-unique revision identity (not reused across generations)
 * @param generation monotonically increasing per distinct desired-state change; a write at a
 *        generation less than or equal to the currently observed generation is a
 *        {@link AdmissionFailureCode#GENERATION_ROLLBACK}
 * @param resourceVersion optimistic-concurrency token; a write whose {@code resourceVersion}
 *        does not match the currently observed value is a
 *        {@link AdmissionFailureCode#STALE_DECISION_WRITE}
 */
public record RevisionId(String id, long generation, long resourceVersion) {

    public RevisionId {
        id = ServiceDescriptor.requireText(id, "id");
        if (generation < 0) {
            throw new IllegalArgumentException("generation must not be negative");
        }
        if (resourceVersion < 0) {
            throw new IllegalArgumentException("resourceVersion must not be negative");
        }
    }

    /** @return true if {@code candidate} both carries a strictly greater generation than this
     *  revision and spends exactly this revision's resourceVersion as its fence */
    public boolean admitsAdvanceTo(final RevisionId candidate) {
        Objects.requireNonNull(candidate, "candidate");
        return candidate.generation > this.generation
                && candidate.resourceVersion == this.resourceVersion;
    }
}
