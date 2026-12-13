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

import java.util.Objects;
import java.util.UUID;

/**
 * An opaque handle a {@link BudgetLedger} returns from {@link BudgetLedger#reserve}. Callers pass it
 * back unchanged to {@link BudgetLedger#reconcile} or {@link BudgetLedger#release}; its value carries
 * no meaning outside the ledger that issued it.
 *
 * @param value the opaque token text; never blank
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record ReservationToken(String value) {

    public ReservationToken {
        Objects.requireNonNull(value, "value must not be null");
        if (value.isBlank()) {
            throw new ChatValidationException("value", "must not be blank");
        }
    }

    /** Generates a fresh, random token. The default (and currently only) way one is minted. */
    public static ReservationToken generate() {
        return new ReservationToken(UUID.randomUUID().toString());
    }
}
