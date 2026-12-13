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

/**
 * Durable, monotonic receipt lifecycle.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum ErasureStatus {
    RECEIVED,
    VERIFYING,
    AUTHORIZED,
    IN_PROGRESS,
    CANCELLED,
    DENIED,
    BLOCKED_LEGAL_HOLD,
    PARTIAL,
    COMPLETED,
    FAILED;

    /**
     * Returns whether the requested lifecycle transition is monotonic and allowed.
     *
     * @param next requested next status
     * @return true when the transition is permitted
     */
    public boolean canTransitionTo(final ErasureStatus next) {
        if (next == null) {
            return false;
        }
        return switch (this) {
            case RECEIVED -> next == VERIFYING || next == CANCELLED || next == FAILED;
            case VERIFYING -> next == AUTHORIZED || next == DENIED ||
                    next == BLOCKED_LEGAL_HOLD || next == CANCELLED || next == FAILED;
            case AUTHORIZED -> next == IN_PROGRESS || next == CANCELLED || next == FAILED;
            case IN_PROGRESS -> next == PARTIAL || next == COMPLETED || next == FAILED;
            default -> false;
        };
    }
}
