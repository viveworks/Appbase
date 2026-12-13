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

import com.viveworks.appbase.ai.ChatRequest;

/**
 * Resolves the {@link BudgetIdentity} a {@link ChatRequest} authorizes and reconciles against.
 * {@code appbase-ai-core} deliberately carries no opinion on where tenant, principal, and budget-scope
 * come from (caller-supplied context, an auth filter, request metadata, ...); the wiring layer that
 * constructs a {@link BudgetingChatModel} supplies this.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
@FunctionalInterface
public interface BudgetIdentityResolver {

    /**
     * @param request the request about to be made
     * @return the identity to authorize and reconcile this call against
     */
    BudgetIdentity resolve(final ChatRequest request);
}
