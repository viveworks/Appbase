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

/**
 * Identifies one style-neutral budget bucket: a tenant/principal pair operating under a named
 * scope (for example, a product area or cost center). {@link BudgetLedger} tracks and enforces
 * one budget limit per distinct {@code BudgetScope}.
 *
 * @author Navaneeth Mysore G
 * @param tenantId tenant identifier
 * @param principalId principal (caller/user/service) identifier within the tenant
 * @param scope named budget scope within the tenant/principal pairing
 * @since 2.0.0
 */
public record BudgetScope(String tenantId, String principalId, String scope) {

    /** Validates that every component is a bounded, non-blank identifier. */
    public BudgetScope {
        tenantId = BudgetIdentifiers.requireIdentifier(tenantId, "tenantId");
        principalId = BudgetIdentifiers.requireIdentifier(principalId, "principalId");
        scope = BudgetIdentifiers.requireIdentifier(scope, "scope");
    }
}
