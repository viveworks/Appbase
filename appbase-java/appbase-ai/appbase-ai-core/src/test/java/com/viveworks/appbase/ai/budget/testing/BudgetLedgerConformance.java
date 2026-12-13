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

package com.viveworks.appbase.ai.budget.testing;

import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.budget.BudgetKey;
import com.viveworks.appbase.ai.budget.BudgetLedger;
import com.viveworks.appbase.ai.budget.BudgetOutcome;
import com.viveworks.appbase.ai.budget.BudgetOverrunException;
import com.viveworks.appbase.ai.budget.BudgetReservation;
import com.viveworks.appbase.ai.budget.BudgetScope;
import com.viveworks.appbase.ai.budget.DuplicateReservationException;
import com.viveworks.appbase.ai.budget.StaleBudgetVersionException;
import org.junit.jupiter.api.Assertions;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;

/**
 * Reusable budget-authorization contract checks for any {@link BudgetLedger} implementation.
 * Every scenario builds its own freshly scoped ledger from the supplied {@link LedgerFactory}, so
 * scenarios never interfere with one another.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BudgetLedgerConformance {

    private BudgetLedgerConformance() {
    }

    /**
     * Runs the complete reservation/reconciliation contract, including concurrency.
     *
     * @param factory factory returning a fresh ledger scoped to one budget and limit
     */
    public static void verify(final LedgerFactory factory) {
        Objects.requireNonNull(factory, "factory");
        verifyReserveAndReconcileActual(factory);
        verifyDuplicateReservationWhileActiveIsIdempotent(factory);
        verifyDuplicateReservationAfterReconciledIsRefused(factory);
        verifyOverrunRefusesWithoutMutatingLedger(factory);
        verifyReleasedOutcomeReturnsFullEstimate(factory);
        verifyAmbiguousOutcomeKeepsFullEstimateCharged(factory);
        verifyDoubleReconciliationIsRefusedAndNotDoubleApplied(factory);
        verifyStaleVersionIsRefused(factory);
        verifyConcurrentReservationsNeverOverAllocateScope(factory);
        verifyConcurrentDuplicateReservationsShareExactlyOneCharge(factory);
    }

    private static void verifyReserveAndReconcileActual(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(scope, "req-1"), 40);
        Assertions.assertEquals(60, ledger.availableUnits(scope));

        ledger.reconcile(reservation, new BudgetOutcome.Actual(new TokenUsage(10, 15)));
        Assertions.assertEquals(75, ledger.availableUnits(scope),
                "actual usage of 25 must replace the 40-unit estimate, leaving 75 of 100");
    }

    private static void verifyDuplicateReservationWhileActiveIsIdempotent(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetKey key = new BudgetKey(scope, "req-1");

        final BudgetReservation first = ledger.reserve(key, 40);
        final BudgetReservation second = ledger.reserve(key, 40);

        Assertions.assertEquals(first, second,
                "a duplicate request for an active reservation must return the same reservation");
        Assertions.assertEquals(60, ledger.availableUnits(scope),
                "a duplicate in-flight request must not be charged a second time");
    }

    private static void verifyDuplicateReservationAfterReconciledIsRefused(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetKey key = new BudgetKey(scope, "req-1");

        final BudgetReservation reservation = ledger.reserve(key, 40);
        ledger.reconcile(reservation, BudgetOutcome.RELEASED);

        Assertions.assertThrows(DuplicateReservationException.class, () -> ledger.reserve(key, 40),
                "a request identity already settled must be refused, not silently re-authorized");
        Assertions.assertEquals(100, ledger.availableUnits(scope),
                "the refused duplicate must not mutate the ledger");
    }

    private static void verifyOverrunRefusesWithoutMutatingLedger(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 50);
        final BudgetKey key = new BudgetKey(scope, "req-1");

        final BudgetOverrunException overrun = Assertions.assertThrows(BudgetOverrunException.class,
                () -> ledger.reserve(key, 60));
        Assertions.assertEquals(60, overrun.estimatedUnits());
        Assertions.assertEquals(50, overrun.availableUnits());
        Assertions.assertEquals(50, ledger.availableUnits(scope),
                "a refused reservation must leave the scope's budget completely unchanged");

        final BudgetReservation afterwards = ledger.reserve(key, 10);
        Assertions.assertEquals(40, ledger.availableUnits(scope),
                "a refused reservation must not leave a phantom entry blocking a later, valid one");
        ledger.reconcile(afterwards, BudgetOutcome.RELEASED);
    }

    private static void verifyReleasedOutcomeReturnsFullEstimate(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(scope, "req-1"), 30);

        ledger.reconcile(reservation, BudgetOutcome.RELEASED);
        Assertions.assertEquals(100, ledger.availableUnits(scope),
                "a released reservation must return its full estimate to the budget");
    }

    private static void verifyAmbiguousOutcomeKeepsFullEstimateCharged(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(scope, "req-1"), 30);

        ledger.reconcile(reservation, BudgetOutcome.AMBIGUOUS);
        Assertions.assertEquals(70, ledger.availableUnits(scope),
                "an ambiguous outcome must keep the full estimate charged, neither released nor " +
                        "re-charged");
    }

    private static void verifyDoubleReconciliationIsRefusedAndNotDoubleApplied(
            final LedgerFactory factory)
    {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetReservation reservation = ledger.reserve(new BudgetKey(scope, "req-1"), 30);

        ledger.reconcile(reservation, new BudgetOutcome.Actual(new TokenUsage(5, 5)));
        Assertions.assertEquals(90, ledger.availableUnits(scope));

        Assertions.assertThrows(StaleBudgetVersionException.class,
                () -> ledger.reconcile(reservation, new BudgetOutcome.Actual(new TokenUsage(100, 100))),
                "reconciling the same reservation a second time must be refused");
        Assertions.assertEquals(90, ledger.availableUnits(scope),
                "a refused second reconciliation must not be applied, even partially");
    }

    private static void verifyStaleVersionIsRefused(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetReservation real = ledger.reserve(new BudgetKey(scope, "req-1"), 20);
        final BudgetReservation stale = new BudgetReservation(real.key(), real.reservationId(),
                real.estimatedUnits(), real.version() + 5);

        Assertions.assertThrows(StaleBudgetVersionException.class,
                () -> ledger.reconcile(stale, BudgetOutcome.RELEASED),
                "a reconciliation carrying a version the ledger never issued must be refused");
        Assertions.assertEquals(80, ledger.availableUnits(scope),
                "a refused stale reconciliation must not mutate the ledger");

        ledger.reconcile(real, BudgetOutcome.RELEASED);
        Assertions.assertEquals(100, ledger.availableUnits(scope),
                "the real reservation must still reconcile correctly afterwards");
    }

    private static void verifyConcurrentReservationsNeverOverAllocateScope(final LedgerFactory factory) {
        final BudgetScope scope = newScope();
        final long limit = 200;
        final int attempts = 50;
        final long unitsPerAttempt = 10;
        final BudgetLedger ledger = factory.create(scope, limit);

        final List<Boolean> results = runConcurrently(attempts, index ->
                reserveSucceeded(ledger, new BudgetKey(scope, "req-" + index), unitsPerAttempt));

        final long successCount = results.stream().filter(Boolean::booleanValue).count();
        Assertions.assertEquals(limit / unitsPerAttempt, successCount,
                "exactly as many concurrent reservations as the limit allows must succeed");
        Assertions.assertEquals(0, ledger.availableUnits(scope),
                "a fully allocated scope must report zero units available, never negative or " +
                        "over-allocated");
    }

    private static void verifyConcurrentDuplicateReservationsShareExactlyOneCharge(
            final LedgerFactory factory)
    {
        final BudgetScope scope = newScope();
        final BudgetLedger ledger = factory.create(scope, 100);
        final BudgetKey key = new BudgetKey(scope, "req-shared");
        final int attempts = 50;

        final List<BudgetReservation> results = runConcurrently(attempts, index ->
                ledger.reserve(key, 10));

        final long distinctReservationIds = results.stream()
                .map(BudgetReservation::reservationId)
                .distinct()
                .count();
        Assertions.assertEquals(1, distinctReservationIds,
                "every concurrent duplicate request for the same key must observe one reservation");
        Assertions.assertEquals(90, ledger.availableUnits(scope),
                "a concurrently duplicated request must still be charged exactly once");
    }

    private static boolean reserveSucceeded(final BudgetLedger ledger, final BudgetKey key,
                                            final long units)
    {
        try {
            ledger.reserve(key, units);
            return true;
        } catch (final BudgetOverrunException overrun) {
            return false;
        }
    }

    private static <T> List<T> runConcurrently(final int count, final IndexedCallable<T> task) {
        // Every submitted task blocks on startGate until the whole cohort has arrived, so the
        // pool must have at least one thread per task -- a capped pool would starve, since no
        // queued task could ever reach the gate to release the others.
        final ExecutorService executor = Executors.newFixedThreadPool(count);
        try {
            final CountDownLatch startGate = new CountDownLatch(1);
            final CountDownLatch readyGate = new CountDownLatch(count);
            final List<Callable<T>> tasks = IntStream.range(0, count)
                    .<Callable<T>>mapToObj(index -> () -> {
                        readyGate.countDown();
                        startGate.await();
                        return task.call(index);
                    })
                    .toList();
            final List<Future<T>> futures = tasks.stream().map(executor::submit).toList();
            Assertions.assertTrue(awaitUninterruptibly(readyGate),
                    "every worker must reach the start gate before being released");
            startGate.countDown();
            final List<T> results = new java.util.ArrayList<>(count);
            for (final Future<T> future : futures) {
                results.add(await(future));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private static <T> T await(final Future<T> future) {
        try {
            return future.get(10, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        } catch (final ExecutionException | TimeoutException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static boolean awaitUninterruptibly(final CountDownLatch latch) {
        try {
            return latch.await(10, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private static BudgetScope newScope() {
        return new BudgetScope("tenant-" + UUID.randomUUID(), "principal-" + UUID.randomUUID(),
                "scope-" + UUID.randomUUID());
    }

    /**
     * Creates a fresh ledger scoped to exactly one budget and limit, for one scenario's exclusive
     * use.
     */
    @FunctionalInterface
    public interface LedgerFactory {
        /**
         * Creates a fresh ledger authorizing exactly {@code scope} up to {@code limit}.
         *
         * @param scope the one scope the returned ledger authorizes against
         * @param limit non-negative unit limit for that scope
         * @return a fresh, independent ledger
         */
        BudgetLedger create(BudgetScope scope, long limit);
    }

    @FunctionalInterface
    private interface IndexedCallable<T> {
        T call(int index) throws Exception;
    }
}
