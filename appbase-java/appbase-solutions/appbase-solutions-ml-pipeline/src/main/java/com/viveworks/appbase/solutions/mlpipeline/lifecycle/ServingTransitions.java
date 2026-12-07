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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import java.util.Set;

public final class ServingTransitions {
    private static final Set<Transition> ALLOWED = Set.of(
            new Transition(ServingState.LOADING, ServingState.READY),
            new Transition(ServingState.LOADING, ServingState.FAILED),
            new Transition(ServingState.READY, ServingState.DRAINING),
            new Transition(ServingState.READY, ServingState.FAILED),
            new Transition(ServingState.DRAINING, ServingState.FAILED));

    private ServingTransitions() {
    }

    public static ServingState requireTransition(ServingState from, ServingState to) {
        if (!ALLOWED.contains(new Transition(from, to))) {
            throw new IllegalStateException("invalid serving transition: " + from + " -> " + to);
        }
        return to;
    }

    public static void requireRemoval(ServingState state) {
        if (state != ServingState.DRAINING && state != ServingState.FAILED) {
            throw new IllegalStateException("activation can be removed only after draining or failure");
        }
    }

    private record Transition(ServingState from, ServingState to) {
    }
}
