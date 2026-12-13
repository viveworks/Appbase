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
import java.util.List;
import java.util.Objects;

/**
 * One normalized governance decision; absent or indeterminate decisions are never represented.
 *
 * @author Navaneeth Mysore G
 * @param outcome normalized fail-closed outcome
 * @param reason sanitized decision reason
 * @param holdRef sanitized legal-hold reference
 * @param reReviewAt mandatory legal-hold re-review time
 * @param retainedScopes policy-approved partial exceptions
 * @param requiresDualApproval whether execution requires two-person approval
 * @since 2.0.0
 */
public record ErasurePolicyDecision(
        ErasurePolicyOutcome outcome,
        String reason,
        String holdRef,
        Instant reReviewAt,
        List<RetainedScopeEntry> retainedScopes,
        boolean requiresDualApproval)
{
    public ErasurePolicyDecision {
        Objects.requireNonNull(outcome, "outcome");
        retainedScopes = List.copyOf(Objects.requireNonNull(retainedScopes, "retainedScopes"));
        switch (outcome) {
            case ALLOWED -> requireEmpty(reason, holdRef, reReviewAt, retainedScopes);
            case DENIED -> requireReasonOnly(reason, holdRef, reReviewAt, retainedScopes);
            case BLOCKED_LEGAL_HOLD -> requireHold(reason, holdRef, reReviewAt, retainedScopes);
            case PARTIAL_EXCEPTION -> requirePartial(reason, holdRef, reReviewAt, retainedScopes);
            default -> throw new IllegalStateException("unsupported policy outcome: " + outcome);
        }
    }

    public static ErasurePolicyDecision allowed(final boolean requiresDualApproval) {
        return new ErasurePolicyDecision(
                ErasurePolicyOutcome.ALLOWED, null, null, null, List.of(), requiresDualApproval);
    }

    public static ErasurePolicyDecision denied(final String reason) {
        return new ErasurePolicyDecision(
                ErasurePolicyOutcome.DENIED, reason, null, null, List.of(), false);
    }

    private static void requireEmpty(
            final String reason,
            final String holdRef,
            final Instant reReviewAt,
            final List<RetainedScopeEntry> retainedScopes)
    {
        if (reason != null || holdRef != null || reReviewAt != null || !retainedScopes.isEmpty()) {
            throw new IllegalArgumentException("allowed decisions cannot carry denial or retention data");
        }
    }

    private static void requireReasonOnly(
            final String reason,
            final String holdRef,
            final Instant reReviewAt,
            final List<RetainedScopeEntry> retainedScopes)
    {
        requireText(reason, "reason");
        if (holdRef != null || reReviewAt != null || !retainedScopes.isEmpty()) {
            throw new IllegalArgumentException("denied decisions may carry only a reason");
        }
    }

    private static void requireHold(
            final String reason,
            final String holdRef,
            final Instant reReviewAt,
            final List<RetainedScopeEntry> retainedScopes)
    {
        requireText(reason, "reason");
        requireText(holdRef, "holdRef");
        Objects.requireNonNull(reReviewAt, "reReviewAt");
        if (!retainedScopes.isEmpty()) {
            throw new IllegalArgumentException("legal holds cannot carry partial exceptions");
        }
    }

    private static void requirePartial(
            final String reason,
            final String holdRef,
            final Instant reReviewAt,
            final List<RetainedScopeEntry> retainedScopes)
    {
        requireText(reason, "reason");
        if (holdRef != null || reReviewAt != null || retainedScopes.isEmpty()) {
            throw new IllegalArgumentException("partial exceptions require retained scopes only");
        }
    }

    private static void requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
