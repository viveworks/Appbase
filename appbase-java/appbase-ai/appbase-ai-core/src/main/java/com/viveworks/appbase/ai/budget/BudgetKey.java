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

/**
 * Full identity for one budget reservation/reconciliation: a {@link BudgetScope} bucket plus the
 * caller-generated request identity being authorized within it.
 *
 * @author Navaneeth Mysore G
 * @param scope budget bucket this request is authorized against
 * @param requestId stable caller-generated request identity, reused verbatim from the chat request
 * @since 2.0.0
 */
public record BudgetKey(BudgetScope scope, String requestId) {

    /** Validates both components. */
    public BudgetKey {
        if (scope == null) {
            throw new ChatValidationException("scope must not be null");
        }
        if (requestId == null || requestId.isBlank()) {
            throw new ChatValidationException("requestId must not be null or blank");
        }
    }
}
