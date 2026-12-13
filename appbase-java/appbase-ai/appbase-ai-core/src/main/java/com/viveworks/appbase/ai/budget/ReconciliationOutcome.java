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
 * How a {@link BudgetReservation} was finally settled: {@link ActualUsageReconciled} (real usage was
 * measured), {@link ReservationReleased} (no provider I/O happened, so nothing was spent), or
 * {@link AmbiguousOutcome} (the provider's own outcome could not be determined, e.g. a timeout with
 * no delivery confirmation). An outcome is never silently treated as zero cost when it is ambiguous.
 * Sealed so callers can switch exhaustively over the three cases.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public sealed interface ReconciliationOutcome
        permits ActualUsageReconciled, ReservationReleased, AmbiguousOutcome {

    /** The token of the {@link BudgetReservation} this outcome settles. */
    ReservationToken token();
}
