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
import com.viveworks.appbase.ai.Usage;

/**
 * Estimates the usage a {@link ChatRequest} will cost, before any provider I/O. The estimate a
 * {@link BudgetingChatModel} reserves; it never substitutes for the actual usage a provider leaf
 * later reports, which is what gets reconciled.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
@FunctionalInterface
public interface UsageEstimator {

    /**
     * @param request the request about to be made
     * @return the estimated usage to reserve
     */
    Usage estimate(final ChatRequest request);
}
