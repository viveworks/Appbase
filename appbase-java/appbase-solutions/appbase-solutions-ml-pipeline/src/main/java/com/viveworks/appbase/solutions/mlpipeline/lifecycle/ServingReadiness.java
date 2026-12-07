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

import java.util.Objects;

public record ServingReadiness(ServingState state, ServingLoadTicket ticket, ServingFailureReason reason) {
    public ServingReadiness {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(ticket, "ticket");
        if ((state == ServingState.FAILED) != (reason != null)) {
            throw new IllegalArgumentException("a failure reason is required only for FAILED readiness");
        }
    }

    public static ServingReadiness loading(ServingLoadTicket ticket) {
        return new ServingReadiness(ServingState.LOADING, ticket, null);
    }

    public static ServingReadiness failed(ServingLoadTicket ticket, ServingFailureReason reason) {
        return new ServingReadiness(ServingState.FAILED, ticket, Objects.requireNonNull(reason, "reason"));
    }
}
