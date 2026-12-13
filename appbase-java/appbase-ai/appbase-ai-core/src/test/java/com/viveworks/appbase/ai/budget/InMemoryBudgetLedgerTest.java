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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.viveworks.appbase.ai.Usage;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * N02's budget-contract suite, run directly against {@link InMemoryBudgetLedger}: concurrent
 * reservation, duplicate reconciliation, overrun, stale version, unknown reservation, release, and
 * ambiguous outcome.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class InMemoryBudgetLedgerTest {

    private static final BudgetIdentity IDENTITY =
            new BudgetIdentity("tenant-1", "principal-1", "scope-1", "request-1");

    private static Usage usdUsage(final String costUsd) {
        return new Usage(1, 1, 2, new BigDecimal(costUsd));
    }

    @Test
    void aReservationWithinBudgetSucceedsAndCanBeReconciledWithActualUsage() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final BudgetReservation reservation = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        StepVerifier.create(ledger.reconcile(reservation.token(), reservation.version(), usdUsage("0.80"), false))
                .expectNextMatches(outcome -> outcome instanceof ActualUsageReconciled actual
                        && actual.actualUsage().costUsd().compareTo(new BigDecimal("0.80")) == 0)
                .verifyComplete();
    }

    @Test
    void aReservationThatWouldExceedTheCapIsRefusedWithZeroSideEffectsOnTheLedger() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("1.00"));
        StepVerifier.create(ledger.reserve(IDENTITY, usdUsage("1.50")))
                .expectError(BudgetExceededException.class)
                .verify();
        // The cap is still fully available: the refused attempt reserved nothing.
        final BudgetReservation afterRefusal = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        assertEquals(new BigDecimal("1.00"), afterRefusal.estimatedUsage().costUsd());
    }

    @Test
    void reconcilingTheSameTokenWithTheSameOutcomeTwiceIsIdempotent() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final BudgetReservation reservation = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        final Usage actual = usdUsage("0.90");
        final ReconciliationOutcome first =
                ledger.reconcile(reservation.token(), reservation.version(), actual, false).block();
        final ReconciliationOutcome second =
                ledger.reconcile(reservation.token(), reservation.version(), actual, false).block();
        assertEquals(first, second);
    }

    @Test
    void reconcilingTheSameTokenWithAConflictingOutcomeFails() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final BudgetReservation reservation = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        ledger.reconcile(reservation.token(), reservation.version(), usdUsage("0.90"), false).block();
        StepVerifier.create(ledger.reconcile(reservation.token(), reservation.version(), usdUsage("0.50"), false))
                .expectError(DuplicateReconciliationException.class)
                .verify();
    }

    @Test
    void reconcilingWithAStaleVersionFails() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final BudgetReservation reservation = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        StepVerifier.create(ledger.reconcile(
                        reservation.token(), reservation.version() + 1, usdUsage("0.50"), false))
                .expectError(StaleReservationVersionException.class)
                .verify();
    }

    @Test
    void reconcilingAnUnknownTokenFails() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        StepVerifier.create(ledger.reconcile(ReservationToken.generate(), 0L, usdUsage("0.50"), false))
                .expectError(UnknownReservationException.class)
                .verify();
    }

    @Test
    void releasingAReservationRecordsZeroUsageAndFreesTheBudget() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("1.00"));
        final BudgetReservation reservation = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        final ReconciliationOutcome outcome = ledger.release(reservation.token(), reservation.version()).block();
        assertInstanceOf(ReservationReleased.class, outcome);
        // The full cap is available again: nothing was actually spent.
        final BudgetReservation again = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        assertEquals(new BigDecimal("1.00"), again.estimatedUsage().costUsd());
    }

    @Test
    void anAmbiguousOutcomeKeepsTheEstimateReservedRatherThanTreatingItAsZeroCost() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("1.00"));
        final BudgetReservation reservation = ledger.reserve(IDENTITY, usdUsage("1.00")).block();
        final ReconciliationOutcome outcome =
                ledger.reconcile(reservation.token(), reservation.version(), null, true).block();
        assertInstanceOf(AmbiguousOutcome.class, outcome);
        // The bucket is still fully committed to the ambiguous estimate: no further room remains.
        StepVerifier.create(ledger.reserve(IDENTITY, usdUsage("0.01")))
                .expectError(BudgetExceededException.class)
                .verify();
    }

    @Test
    void concurrentReservationsNearTheCapAdmitExactlyAsManyAsFit() throws InterruptedException {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("1.00"));
        final int attempts = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(attempts);
        final CountDownLatch ready = new CountDownLatch(attempts);
        final CountDownLatch go = new CountDownLatch(1);
        final List<Boolean> admitted = new CopyOnWriteArrayList<>();
        try {
            IntStream.range(0, attempts).forEach(i -> pool.submit(() -> {
                ready.countDown();
                awaitUninterruptibly(go);
                try {
                    ledger.reserve(IDENTITY, usdUsage("1.00")).block();
                    admitted.add(Boolean.TRUE);
                } catch (final BudgetExceededException refused) {
                    admitted.add(Boolean.FALSE);
                }
            }));
            assertTrue(ready.await(5, TimeUnit.SECONDS), "workers never reached the starting line");
            go.countDown();
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS), "workers never finished");
        }
        final long admittedCount = admitted.stream().filter(Boolean.TRUE::equals).count();
        assertEquals(1, admittedCount, "a 1.00 cap with 1.00-cost attempts must admit exactly one");
    }

    private static void awaitUninterruptibly(final CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (final InterruptedException interruptedException) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
