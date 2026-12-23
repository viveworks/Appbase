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

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Cross-style single-flight registry keyed by ledger identity and budget key.
 *
 * <p>Package-private on purpose: it is shared implementation machinery for the reactive and
 * blocking decorators, not a public budget-policy contract.</p>
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
final class BudgetCallRegistry {

    private static final ConcurrentMap<BudgetLedger, ConcurrentMap<BudgetKey, Boolean>>
            IN_FLIGHT_KEYS_BY_LEDGER = new ConcurrentHashMap<>();

    private BudgetCallRegistry() {
    }

    static boolean begin(final BudgetLedger ledger, final BudgetKey key) {
        return IN_FLIGHT_KEYS_BY_LEDGER
                .computeIfAbsent(ledger, ignored -> new ConcurrentHashMap<>())
                .putIfAbsent(key, Boolean.TRUE) == null;
    }

    static void end(final BudgetLedger ledger, final BudgetKey key) {
        final ConcurrentMap<BudgetKey, Boolean> keys = IN_FLIGHT_KEYS_BY_LEDGER.get(ledger);
        if (keys != null) {
            keys.remove(key);
        }
    }
}
