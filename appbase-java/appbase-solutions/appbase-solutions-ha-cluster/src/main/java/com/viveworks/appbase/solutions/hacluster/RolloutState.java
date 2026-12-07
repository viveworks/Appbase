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

import java.util.Set;

/** States of one revision's staged rollout. Only the transitions in
 * {@link #canTransitionTo(RolloutState)} are legal; any other requested transition is an
 * {@link AdmissionFailureCode#ILLEGAL_STATE_TRANSITION}.
 * @author Navaneeth Mysore G
 */
public enum RolloutState {
    /** First install of the only revision that will ever occupy this slot; not yet serving. */
    PENDING,
    /** Serving effective traffic; the only state a no-op re-apply may stay in. */
    STABLE,
    /** A staged, health-gated successor to a {@link #STABLE} revision; not yet serving. */
    CANDIDATE,
    /** A {@link #CANDIDATE} that failed its health gate and is being withdrawn. */
    ROLLING_BACK,
    /** A revision whose rollout failed and will not be retried under this revision id. */
    FAILED;

    private static final Set<RolloutState> FROM_PENDING = Set.of(STABLE, FAILED);
    private static final Set<RolloutState> FROM_STABLE = Set.of(STABLE, CANDIDATE);
    private static final Set<RolloutState> FROM_CANDIDATE = Set.of(STABLE, ROLLING_BACK, FAILED);
    private static final Set<RolloutState> FROM_ROLLING_BACK = Set.of(STABLE, FAILED);
    private static final Set<RolloutState> FROM_FAILED = Set.of();

    /** @return true if a transition from this state to {@code next} is legal */
    public boolean canTransitionTo(final RolloutState next) {
        return switch (this) {
            case PENDING -> FROM_PENDING.contains(next);
            case STABLE -> FROM_STABLE.contains(next);
            case CANDIDATE -> FROM_CANDIDATE.contains(next);
            case ROLLING_BACK -> FROM_ROLLING_BACK.contains(next);
            case FAILED -> FROM_FAILED.contains(next);
        };
    }
}
