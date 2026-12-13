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

package com.viveworks.appbase.ai;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A provider-neutral token/cost measurement. Callers never learn whether a given {@code Usage} value
 * is an estimate or an actual, reconciled figure from the value alone; that distinction belongs to
 * whichever {@code BudgetLedger} record wraps it (a later epic task), not to this model.
 *
 * @param promptTokens     tokens consumed by the request side of the exchange; never negative
 * @param completionTokens tokens produced on the response side; never negative
 * @param totalTokens      the total tokens the measurement represents; never negative, and never
 *                         less than {@code promptTokens + completionTokens}
 * @param costUsd          the cost this measurement represents, in US dollars; never negative
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record Usage(long promptTokens, long completionTokens, long totalTokens, BigDecimal costUsd) {

    public Usage {
        Objects.requireNonNull(costUsd, "costUsd must not be null");
        if (promptTokens < 0) {
            throw new ChatValidationException("promptTokens", "must not be negative");
        }
        if (completionTokens < 0) {
            throw new ChatValidationException("completionTokens", "must not be negative");
        }
        if (totalTokens < 0) {
            throw new ChatValidationException("totalTokens", "must not be negative");
        }
        if (totalTokens < promptTokens + completionTokens) {
            throw new ChatValidationException(
                    "totalTokens", "must not be less than promptTokens + completionTokens");
        }
        if (costUsd.signum() < 0) {
            throw new ChatValidationException("costUsd", "must not be negative");
        }
    }
}
