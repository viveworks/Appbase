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

package com.viveworks.appbase.solutions.datapipeline;

import java.util.Objects;

/** Stable scheduler-facing policy; it never grants data-commit authority.
 * @author Navaneeth Mysore G
 * @param compiler selected compiler identity
 * @param retryLimit bounded retry count
 * @param cancellationEnabled whether cancellation is supported
 * @param backfillEnabled whether backfill is supported
 */
public record OrchestrationPolicy(String compiler, int retryLimit, boolean cancellationEnabled,
                                  boolean backfillEnabled)
{
    public OrchestrationPolicy {
        compiler = requireText(compiler, "compiler");
        if (retryLimit < 0) {
            throw new IllegalArgumentException("retryLimit must not be negative");
        }
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
