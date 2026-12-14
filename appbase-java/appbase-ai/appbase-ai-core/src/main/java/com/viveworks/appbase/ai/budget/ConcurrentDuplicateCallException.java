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

import java.io.Serial;

/**
 * A reservation was requested for a {@link BudgetKey} that already has another reservation
 * actively in flight through this same {@link BudgetingChatModel} instance. Unlike {@link
 * DuplicateReservationException}, the prior reservation for this key has not reconciled yet -- it
 * is a genuinely concurrent duplicate call racing the first, not a replay of an already-settled
 * request identity. Refusing it before any provider I/O is what keeps a concurrently duplicated
 * call from invoking the delegate a second time while the first invocation's real outcome is still
 * unknown: reservation idempotency at the ledger is not the same thing as request idempotency at
 * the decorator, and only the decorator can see that the second call is still racing the first.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ConcurrentDuplicateCallException extends AbstractBudgetPolicyException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a concurrent-duplicate-call refusal.
     *
     * @param key budget identity, already in flight, the refusal applies to
     */
    public ConcurrentDuplicateCallException(final BudgetKey key) {
        super("another reservation for this request identity is already active; a concurrently " +
                "duplicated call is refused before reaching the provider", key);
    }
}
