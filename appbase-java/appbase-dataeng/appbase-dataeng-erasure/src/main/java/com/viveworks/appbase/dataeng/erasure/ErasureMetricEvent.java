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

package com.viveworks.appbase.dataeng.erasure;

import com.viveworks.appbase.dataeng.subjectregistry.ErasureMechanism;
import com.viveworks.appbase.dataeng.subjectregistry.LocationClass;

import java.util.Objects;

/**
 * Low-cardinality metric event that deliberately contains no tenant, subject, or raw identifier.
 *
 * @author Navaneeth Mysore G
 * @param status lifecycle status
 * @param locationClass location class, when applicable
 * @param mechanism mechanism, when applicable
 * @param outcome bounded metric outcome
 * @since 2.0.0
 */
public record ErasureMetricEvent(
        ErasureStatus status,
        LocationClass locationClass,
        ErasureMechanism mechanism,
        String outcome)
{
    public ErasureMetricEvent {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(outcome, "outcome");
        if (outcome.isBlank()) {
            throw new IllegalArgumentException("outcome must not be blank");
        }
    }
}
