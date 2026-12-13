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

package com.viveworks.appbase.ai.budget;

import com.viveworks.appbase.ai.ChatValidationException;

import java.util.Objects;

/**
 * Whether the provider call actually ran, and what it used, could not be determined (e.g. a timeout
 * with no delivery confirmation, or a cancelled call whose in-flight state is unknown). An ambiguous
 * outcome is never collapsed into zero cost or into the original estimate; it is reported as its own
 * case so a caller or operator can apply an explicit reconciliation policy.
 *
 * @param token  the settled reservation's token
 * @param reason a short, non-sensitive description of why the outcome is ambiguous
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record AmbiguousOutcome(ReservationToken token, String reason) implements ReconciliationOutcome {

    public AmbiguousOutcome {
        Objects.requireNonNull(token, "token must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        if (reason.isBlank()) {
            throw new ChatValidationException("reason", "must not be blank");
        }
    }
}
