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
 * Estimates the units a {@link ChatRequest} will cost, strictly before any provider I/O. Pricing
 * and tokenization are provider-specific and deliberately left outside this provider-neutral
 * core; either API style's leaf or governing layer supplies the real implementation.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@FunctionalInterface
public interface BudgetEstimator {

    /**
     * Returns a non-negative pre-I/O estimate for {@code request}.
     *
     * @param request request about to be authorized
     * @return non-negative estimated units
     */
    long estimateUnits(ChatRequest request);
}
