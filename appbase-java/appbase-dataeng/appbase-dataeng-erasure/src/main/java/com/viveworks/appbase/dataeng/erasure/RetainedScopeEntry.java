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
 * One policy-approved retained scope with statutory authority and mandatory re-review.
 *
 * @author Navaneeth Mysore G
 * @param scope retained logical scope
 * @param statutoryGround statutory retention authority
 * @param reReviewAt mandatory policy re-review time
 * @since 2.0.0
 */
public record RetainedScopeEntry(String scope, String statutoryGround, Instant reReviewAt) {
    public RetainedScopeEntry {
        scope = requireText(scope, "scope");
        statutoryGround = requireText(statutoryGround, "statutoryGround");
        Objects.requireNonNull(reReviewAt, "reReviewAt");
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
