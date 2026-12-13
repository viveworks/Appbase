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

import com.viveworks.appbase.ai.Usage;

import java.util.Objects;

/**
 * The provider call completed and its actual usage was measured and reconciled against the original
 * reservation's estimate.
 *
 * @param token       the settled reservation's token
 * @param actualUsage the measured usage the ledger now records in place of the estimate
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record ActualUsageReconciled(ReservationToken token, Usage actualUsage) implements ReconciliationOutcome {

    public ActualUsageReconciled {
        Objects.requireNonNull(token, "token must not be null");
        Objects.requireNonNull(actualUsage, "actualUsage must not be null");
    }
}
