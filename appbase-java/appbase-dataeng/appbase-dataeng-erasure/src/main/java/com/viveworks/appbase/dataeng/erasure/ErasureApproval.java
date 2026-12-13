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

import java.time.Instant;
import java.util.Objects;

/**
 * Distinct-principal approval evidence for an authorized erasure.
 *
 * @author Navaneeth Mysore G
 * @param requestingPrincipal principal that requested erasure
 * @param approvingPrincipal second approving principal
 * @param proofRef sanitized approval-proof reference
 * @param approvedAt approval time
 * @since 2.0.0
 */
public record ErasureApproval(
        String requestingPrincipal,
        String approvingPrincipal,
        String proofRef,
        Instant approvedAt)
{
    public ErasureApproval {
        requestingPrincipal = requireText(requestingPrincipal, "requestingPrincipal");
        approvingPrincipal = requireText(approvingPrincipal, "approvingPrincipal");
        proofRef = requireText(proofRef, "proofRef");
        Objects.requireNonNull(approvedAt, "approvedAt");
        if (requestingPrincipal.equals(approvingPrincipal)) {
            throw new ErasureAuthorizationException();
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
