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

/** Stable reason codes for fail-closed cluster admission.
 * @author Navaneeth Mysore G
 */
public enum AdmissionFailureCode {
    DUPLICATE_SERVICE,
    UNKNOWN_DEPENDENCY,
    CYCLIC_DEPENDENCY,
    MUTABLE_IMAGE,
    INLINE_SECRET,
    MISSING_PROBE,
    MISSING_RESOURCES,
    UNSAFE_TOPOLOGY,
    UNAVAILABLE_CAPABILITY,
    CLOSED_SOURCE_DEPENDENCY,
    GENERATION_ROLLBACK,
    DUPLICATE_REVISION,
    STALE_DECISION_WRITE,
    ILLEGAL_STATE_TRANSITION
}
