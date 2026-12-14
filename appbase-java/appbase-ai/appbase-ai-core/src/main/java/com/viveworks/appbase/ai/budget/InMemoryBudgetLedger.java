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
     * @throws ChatValidationException if scope is null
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
            final long available = clampNonNegative(saturatingSubtract(scopeLedger.limit, scopeLedger.charged));
            if (estimatedUnits > available) {
                throw new BudgetOverrunException(key, estimatedUnits, available);
            }
            accumulate(scopeLedger, estimatedUnits);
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
            final long chargedUnits = outcome.chargedUnits(current.estimatedUnits);
            final long delta = saturatingSubtract(chargedUnits, current.estimatedUnits);
            accumulate(scopeLedger, delta);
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
            return clampNonNegative(saturatingSubtract(scopeLedger.limit, scopeLedger.charged));
        } finally {
            scopeLedger.lock.unlock();
        }
    }

    /**
     * Applies {@code delta} to a scope's running charge, tracking any amount plain saturation
     * would otherwise silently discard as sticky {@link ScopeLedger#excessDebt}, so a later
     * reduction (a release, or an actual lower than its estimate) can never expose capacity that
     * was never truly available. Saturating {@code charged} alone at {@link Long#MAX_VALUE} loses
     * the magnitude of how far over that true total really was; without tracking the discarded
     * remainder, an unrelated later reduction would subtract from the saturated value as if it
     * were exact, surfacing availability that the real, unclamped total never had.
     *
     * <p>A non-negative {@code delta} (a reservation, or a reconciliation that raises the charge)
     * that would overflow records its overflow as debt instead of discarding it. A negative
     * {@code delta} is absorbed by any outstanding debt first, and only reduces the visible charge
     * once that debt reaches zero.
     *
     * @param scopeLedger scope whose charge is being adjusted
     * @param delta signed amount to apply
     */
    private static void accumulate(final ScopeLedger scopeLedger, final long delta) {
        if (delta >= 0) {
            try {
                scopeLedger.charged = Math.addExact(scopeLedger.charged, delta);
            } catch (final ArithmeticException overflow) {
                final long room = saturatingSubtract(Long.MAX_VALUE, scopeLedger.charged);
                final long discarded = saturatingSubtract(delta, room);
                scopeLedger.excessDebt = saturatingAdd(scopeLedger.excessDebt, discarded);
                scopeLedger.charged = Long.MAX_VALUE;
            }
            return;
        }
        long reduction;
        try {
            reduction = Math.negateExact(delta);
        } catch (final ArithmeticException overflow) {
            reduction = Long.MAX_VALUE;
        }
        if (scopeLedger.excessDebt > 0) {
            final long absorbed = Math.min(reduction, scopeLedger.excessDebt);
            scopeLedger.excessDebt -= absorbed;
            reduction = saturatingSubtract(reduction, absorbed);
        }
        if (reduction > 0) {
            scopeLedger.charged = saturatingSubtract(scopeLedger.charged, reduction);
        }
    }

    /**
     * Adds {@code delta} to {@code base}, saturating at {@link Long#MAX_VALUE} or {@link
     * Long#MIN_VALUE} instead of wrapping around on overflow. A saturated result still
     * represents, conservatively, "at least this much" -- never a smaller or sign-flipped amount
     * that could look like spare or negative budget.
     *
     * @param base running total to add to
     * @param delta amount to add, positive or negative
     * @return the saturated sum
     */
    private static long saturatingAdd(final long base, final long delta) {
        try {
            return Math.addExact(base, delta);
        } catch (final ArithmeticException overflow) {
            return delta > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
    }

    /**
     * Subtracts {@code subtrahend} from {@code minuend}, saturating at {@link Long#MAX_VALUE} or
     * {@link Long#MIN_VALUE} instead of wrapping around on overflow.
     *
     * @param minuend value subtracted from
     * @param subtrahend value subtracted
     * @return the saturated difference
     */
    private static long saturatingSubtract(final long minuend, final long subtrahend) {
        try {
            return Math.subtractExact(minuend, subtrahend);
        } catch (final ArithmeticException overflow) {
            return minuend > subtrahend ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
    }

    /**
     * Clamps a possibly-negative internal quantity to the non-negative range this ledger's public
     * contract promises for {@link #availableUnits} and for the available-units refusal detail on
     * {@link BudgetOverrunException}. The ledger's own internal {@code charged} bookkeeping may
     * still legitimately exceed a scope's limit (real usage can exceed its estimate, or the limit
     * itself); only the public surface is clamped at zero.
     *
     * @param value internal quantity that may be negative
     * @return {@code value}, or zero if {@code value} is negative
     */
    private static long clampNonNegative(final long value) {
        return Math.max(0L, value);
    }

    private enum EntryState {
        ACTIVE, RECONCILED
    }

    private static final class ScopeLedger {
        private final ReentrantLock lock = new ReentrantLock();
        private final long limit;
        private long charged;
        private long excessDebt;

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
}
