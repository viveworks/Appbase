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
import java.util.Objects;

/** The observed status of one {@link RevisionId} at one point in its {@link RolloutState}
 * lifecycle. A real control-plane's reconciliation loop (watch replay, lease transfer, crash
 * recovery) is exercised against this contract by the fake harness the Plan assigns to N01's
 * remaining acceptance criteria; this record defines only the shape and the two invariants a
 * harness or a real provider must preserve: {@link #isLegalAdvanceFrom(RolloutStatus)} and
 * monotonic {@code observedGeneration} on every condition.
 * @author Navaneeth Mysore G
 * @param revision the revision this status describes
 * @param state current lifecycle state
 * @param conditions conditions observed for this status, each independently generation-stamped
 */
public record RolloutStatus(RevisionId revision, RolloutState state, List<RolloutCondition> conditions) {

    public RolloutStatus {
        Objects.requireNonNull(revision, "revision");
        Objects.requireNonNull(state, "state");
        conditions = List.copyOf(Objects.requireNonNull(conditions, "conditions"));
    }

    /** @return true if moving from {@code previous} to this status is a legal, monotonic advance:
     *  the state transition is allowed, the revision's generation never decreases, and no
     *  condition here was observed at a generation older than {@code previous}'s own revision. */
    public boolean isLegalAdvanceFrom(final RolloutStatus previous) {
        Objects.requireNonNull(previous, "previous");
        if (revision.generation() < previous.revision().generation()) {
            return false;
        }
        if (revision.generation() == previous.revision().generation() && state != previous.state()
                && !previous.state().canTransitionTo(state))
        {
            return false;
        }
        if (revision.generation() > previous.revision().generation() && !previous.state().canTransitionTo(state)) {
            return false;
        }
        return conditions.stream().allMatch(c -> c.observedGeneration() >= previous.revision().generation());
    }
}
