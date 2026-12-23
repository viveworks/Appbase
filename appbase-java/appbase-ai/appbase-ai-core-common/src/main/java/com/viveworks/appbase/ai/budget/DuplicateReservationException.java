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
 * A style-neutral reservation was requested for a {@link BudgetKey} whose prior reservation already
 * reconciled. This is a genuine replay of an already-settled request identity, refused before
 * any provider I/O rather than silently re-authorized.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class DuplicateReservationException extends AbstractBudgetPolicyException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a duplicate-reservation refusal.
     *
     * @param key budget identity, already reconciled, the refusal applies to
     */
    public DuplicateReservationException(final BudgetKey key) {
        super("request identity already reconciled; a settled reservation cannot be " +
                "re-authorized", key);
    }
}
