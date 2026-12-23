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

import com.viveworks.appbase.ai.ChatProviderException;

/**
 * Classifies a failed or cancelled call from either API style into the {@link BudgetOutcome} its reservation
 * should reconcile from.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@FunctionalInterface
public interface BudgetOutcomeClassifier {

    /**
     * Classifies {@code failure} into the outcome its reservation should reconcile from.
     *
     * @param failure the provider failure observed in place of a response
     * @return the outcome to reconcile
     */
    BudgetOutcome classify(Throwable failure);

    /**
     * Returns a classifier that releases a reservation only for failures whose provider-neutral
     * error code marks them as definitely never having reached billable provider work --
     * authentication, authorization, request validation, throttling, and explicit cancellation
     * -- and otherwise treats the outcome as ambiguous. A timeout, an unavailable provider, a
     * malformed response, an unmapped provider failure, or any failure that is not even a
     * {@link ChatProviderException} could all mean the provider ran and simply failed to report
     * back, so none of them is optimistically released.
     *
     * @return the conservative default classifier
     */
    static BudgetOutcomeClassifier conservativeDefault() {
        return failure -> {
            if (failure instanceof ChatProviderException providerFailure) {
                return switch (providerFailure.errorCode()) {
                    case AUTHENTICATION, AUTHORIZATION, INVALID_REQUEST, THROTTLED, CANCELLED ->
                            BudgetOutcome.RELEASED;
                    case TIMEOUT, PROVIDER_UNAVAILABLE, INVALID_RESPONSE, UNKNOWN ->
                            BudgetOutcome.AMBIGUOUS;
                };
            }
            return BudgetOutcome.AMBIGUOUS;
        };
    }
}
