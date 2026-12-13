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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Deterministic, thread-safe in-memory {@link BudgetLedger}. Serves both as the reference
 * implementation {@link com.viveworks.appbase.ai.budget.BudgetingChatModel} is built against and
 * as the fixture the shared budget contract test suite runs against.
 *
 * <p>Each {@link BudgetScope} is given a fixed limit at construction and is never auto-created.
 * All bookkeeping for a scope -- the check-reserve-charge sequence in {@link #reserve} and the
 * version check and charge adjustment in {@link #reconcile} -- is serialized behind one lock per
 * scope, so concurrent callers can never jointly over-allocate it, and a reservation can never be
 * reconciled more than once.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class InMemoryBudgetLedger implements BudgetLedger {

    private enum EntryState {
        ACTIVE, RECONCILED
    }

    private static final class ScopeLedger {
        private final ReentrantLock lock = new ReentrantLock();
        private final long limit;
        private long charged;

        private ScopeLedger(final long limit) {
            this.limit = limit;
        }
    }

    private static final class Entry {
        private final String reservationId;
        private final long estimatedUnits;
        private long version;
        private EntryState state;

        private Entry(final String reservationId, final long estimatedUnits, final long version,
                      final EntryState state)
        {
            this.reservationId = reservationId;
            this.estimatedUnits = estimatedUnits;
            this.version = version;
            this.state = state;
        }

        private BudgetReservation toReservation(final BudgetKey key) {
            return new BudgetReservation(key, reservationId, estimatedUnits, version);
        }
    }

    private final Map<BudgetScope, ScopeLedger> scopes;
    private final Map<BudgetKey, Entry> entries = new ConcurrentHashMap<>();

    /**
     * Creates a ledger with a fixed budget limit per scope.
     *
     * @param limits non-negative unit limit for every scope this ledger will authorize against
     */
    public InMemoryBudgetLedger(final Map<BudgetScope, Long> limits) {
        if (limits == null) {
            throw new ChatValidationException("limits must not be null");
        }
        final Map<BudgetScope, ScopeLedger> built = new ConcurrentHashMap<>();
        limits.forEach((scope, limit) -> {
            if (scope == null) {
                throw new ChatValidationException("scope must not be null");
            }
            if (limit == null || limit < 0) {
                throw new ChatValidationException("limit must not be null or negative");
            }
            built.put(scope, new ScopeLedger(limit));
        });
        this.scopes = built;
    }

    /**
     * Creates a ledger with a single scope's budget limit.
     *
     * @param scope the one scope this ledger authorizes against
     * @param limit non-negative unit limit for that scope
     * @return a ledger scoped to exactly that one budget
     */
    public static InMemoryBudgetLedger withLimit(final BudgetScope scope, final long limit) {
        if (scope == null) {
            throw new ChatValidationException("scope must not be null");
        }
        return new InMemoryBudgetLedger(Map.of(scope, limit));
    }

    @Override
    public BudgetReservation reserve(final BudgetKey key, final long estimatedUnits) {
        if (key == null) {
            throw new ChatValidationException("key must not be null");
        }
        if (estimatedUnits < 0) {
            throw new ChatValidationException("estimatedUnits must not be negative");
        }
        final ScopeLedger scopeLedger = scopes.get(key.scope());
        if (scopeLedger == null) {
            throw new BudgetOverrunException(key, estimatedUnits, 0);
        }
        scopeLedger.lock.lock();
        try {
            final Entry existing = entries.get(key);
            if (existing != null) {
                if (existing.state == EntryState.RECONCILED) {
                    throw new DuplicateReservationException(key);
                }
                return existing.toReservation(key);
            }
            final long available = scopeLedger.limit - scopeLedger.charged;
            if (estimatedUnits > available) {
                throw new BudgetOverrunException(key, estimatedUnits, available);
            }
            scopeLedger.charged += estimatedUnits;
            final Entry entry = new Entry(UUID.randomUUID().toString(), estimatedUnits, 1L,
                    EntryState.ACTIVE);
            entries.put(key, entry);
            return entry.toReservation(key);
        } finally {
            scopeLedger.lock.unlock();
        }
    }

    @Override
    public void reconcile(final BudgetReservation reservation, final BudgetOutcome outcome) {
        if (reservation == null) {
            throw new ChatValidationException("reservation must not be null");
        }
        if (outcome == null) {
            throw new ChatValidationException("outcome must not be null");
        }
        final BudgetKey key = reservation.key();
        final ScopeLedger scopeLedger = scopes.get(key.scope());
        if (scopeLedger == null) {
            throw new StaleBudgetVersionException(key);
        }
        scopeLedger.lock.lock();
        try {
            final Entry current = entries.get(key);
            if (current == null || current.state != EntryState.ACTIVE ||
                    current.version != reservation.version() ||
                    !current.reservationId.equals(reservation.reservationId()))
            {
                throw new StaleBudgetVersionException(key);
            }
            final long chargedUnits = switch (outcome) {
                case BudgetOutcome.Actual actual -> actual.usage().totalTokens();
                case BudgetOutcome.Released released -> 0L;
                case BudgetOutcome.Ambiguous ambiguous -> current.estimatedUnits;
            };
            scopeLedger.charged += chargedUnits - current.estimatedUnits;
            current.version = current.version + 1;
            current.state = EntryState.RECONCILED;
        } finally {
            scopeLedger.lock.unlock();
        }
    }

    @Override
    public long availableUnits(final BudgetScope scope) {
        if (scope == null) {
            throw new ChatValidationException("scope must not be null");
        }
        final ScopeLedger scopeLedger = scopes.get(scope);
        if (scopeLedger == null) {
            return 0L;
        }
        scopeLedger.lock.lock();
        try {
            return scopeLedger.limit - scopeLedger.charged;
        } finally {
            scopeLedger.lock.unlock();
        }
    }
}
