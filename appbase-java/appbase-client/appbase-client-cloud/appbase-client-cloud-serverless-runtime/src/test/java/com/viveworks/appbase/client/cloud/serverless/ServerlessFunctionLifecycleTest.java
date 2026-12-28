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

package com.viveworks.appbase.client.cloud.serverless;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.Closeable;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerlessFunctionLifecycleTest {

    @Test
    @Timeout(10)
    void concurrentFirstInvoke_initializesExactlyOnce() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final CountDownLatch releaseInit = new CountDownLatch(1);
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> {
            factoryCalls.incrementAndGet();
            try {
                releaseInit.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return input -> "handled:" + input;
        });

        final int threadCount = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch ready = new CountDownLatch(threadCount);
        final CountDownLatch go = new CountDownLatch(1);
        try {
            final List<Future<String>> futures = new CopyOnWriteArrayList<>();
            for (int i = 0; i < threadCount; i++) {
                final int id = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return lifecycle.handle("req-" + id);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            // Give every thread a chance to reach the factory before releasing it, so the test
            // actually exercises concurrent contention rather than serialized calls.
            Thread.sleep(100);
            releaseInit.countDown();

            for (Future<String> f : futures) {
                assertTrue(f.get(5, TimeUnit.SECONDS).startsWith("handled:"));
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, factoryCalls.get(), "factory must be invoked exactly once across concurrent first callers");
    }

    @Test
    void cachedSuccess_doesNotReinitialize() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> {
            factoryCalls.incrementAndGet();
            return input -> "ok:" + input;
        });

        assertEquals("ok:a", lifecycle.handle("a"));
        assertEquals("ok:b", lifecycle.handle("b"));
        assertEquals("ok:c", lifecycle.handle("c"));

        assertEquals(1, factoryCalls.get(), "a successful init must be cached, not repeated on later warm invocations");
    }

    @Test
    void failedInitialization_isNotCached_andRetries() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> {
            if (factoryCalls.incrementAndGet() == 1) {
                throw new IllegalStateException("cold start dependency unavailable");
            }
            return input -> "recovered:" + input;
        });

        final FunctionBootstrapException first = assertThrows(FunctionBootstrapException.class,
                () -> lifecycle.handle("first"));
        assertTrue(first.getCause() instanceof IllegalStateException);

        // Second call must retry bootstrap from scratch, not replay the cached failure.
        assertEquals("recovered:second", lifecycle.handle("second"));
        assertEquals(2, factoryCalls.get());

        // Once recovered, the successful instance is cached like any other success.
        assertEquals("recovered:third", lifecycle.handle("third"));
        assertEquals(2, factoryCalls.get());
    }

    @Test
    void failClosedBootstrapSelection_nullFactoryResultFailsClosed() {
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> null);

        final FunctionBootstrapException ex = assertThrows(FunctionBootstrapException.class,
                () -> lifecycle.handle("anything"));
        assertTrue(ex.getMessage().contains("failing closed"));
    }

    @Test
    void failClosedBootstrapSelection_unresolvableHandlerFailsClosedNotSilently() {
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> {
            throw new ClassCastException("configured handler class could not be instantiated");
        });

        final FunctionBootstrapException ex = assertThrows(FunctionBootstrapException.class,
                () -> lifecycle.handle("anything"));
        assertTrue(ex.getCause() instanceof ClassCastException);
    }

    @Test
    @Timeout(10)
    @SuppressWarnings("checkstyle:IllegalCatch")
    void cancellation_interruptedWaiterThrowsAndRestoresInterruptFlag() throws Exception {
        final CountDownLatch waiterBlocked = new CountDownLatch(1);
        final CountDownLatch releaseInit = new CountDownLatch(1);
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> {
            try {
                releaseInit.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return input -> input;
        });

        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final AtomicReference<Boolean> interruptFlagAfter = new AtomicReference<>();
        final Thread waiter = new Thread(() -> {
            try {
                waiterBlocked.countDown();
                lifecycle.handle("x");
            } catch (Throwable waiterFailure) {
                thrown.set(waiterFailure);
                interruptFlagAfter.set(Thread.currentThread().isInterrupted());
            }
        });
        waiter.start();
        assertTrue(waiterBlocked.await(5, TimeUnit.SECONDS));
        Thread.sleep(50);
        waiter.interrupt();
        waiter.join(5_000);

        assertFalse(waiter.isAlive(), "waiter must not hang past interruption");
        assertTrue(thrown.get() instanceof FunctionBootstrapException,
                "an interrupted waiter must fail closed, not hang or silently return null");
        assertTrue(Boolean.TRUE.equals(interruptFlagAfter.get()),
                "interrupt status must be restored on the waiting thread, not swallowed");

        releaseInit.countDown();
    }

    @Test
    void deadlineAlreadyPassed_failsClosedWithoutInvokingDelegate() {
        final AtomicInteger invocations = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(
                () -> input -> {
                    invocations.incrementAndGet();
                    return input;
                });

        final Instant pastDeadline = Instant.now().minus(Duration.ofSeconds(1));
        assertThrows(FunctionDeadlineExceededException.class, () -> lifecycle.handle("x", pastDeadline));
        assertEquals(0, invocations.get(), "a deadline already in the past must never reach the delegate");
    }

    @Test
    void close_closesDelegateWhenInitSucceeded() throws Exception {
        final AtomicInteger closeCalls = new AtomicInteger();
        class ClosingFunction implements AppbaseFunction<String, String>, Closeable {
            @Override
            public String handle(final String input) {
                return input;
            }

            @Override
            public void close() {
                closeCalls.incrementAndGet();
            }
        }

        final ServerlessFunctionLifecycle<String, String> lifecycle =
                new ServerlessFunctionLifecycle<>(ClosingFunction::new);
        lifecycle.handle("warm it up");
        lifecycle.close();

        assertEquals(1, closeCalls.get());
    }

    @Test
    void close_isNoOpWhenNeverInitialized() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(() -> {
            factoryCalls.incrementAndGet();
            return input -> input;
        });

        lifecycle.close();

        assertEquals(0, factoryCalls.get(), "close() on a never-invoked lifecycle must not trigger bootstrap");
    }

    @Test
    @Timeout(10)
    void close_isBoundedWhenDelegateCloseHangs() {
        class HangingFunction implements AppbaseFunction<String, String>, Closeable {
            @Override
            public String handle(final String input) {
                return input;
            }

            @Override
            public void close() throws IOException {
                try {
                    Thread.sleep(60_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(
                HangingFunction::new, FunctionTelemetry.NOOP, Duration.ofMillis(200));
        assertThrows(Exception.class, () -> {
            lifecycle.handle("warm it up");
            lifecycle.close();
        });
    }

    @Test
    void dependencyMutation_separateLifecyclesAreIndependent() throws Exception {
        final ServerlessFunctionLifecycle<String, String> configA =
                new ServerlessFunctionLifecycle<>(() -> input -> "A:" + input);
        final ServerlessFunctionLifecycle<String, String> configB =
                new ServerlessFunctionLifecycle<>(() -> input -> "B:" + input);

        assertEquals("A:x", configA.handle("x"));
        assertEquals("B:x", configB.handle("x"));
        assertNotSame(configA, configB);
    }

    @Test
    void telemetry_initAndInvokeHooksFireInOrder() throws Exception {
        final List<String> events = new CopyOnWriteArrayList<>();
        final FunctionTelemetry telemetry = new FunctionTelemetry() {
            @Override
            public void onInitStart() {
                events.add("initStart");
            }

            @Override
            public void onInitSuccess(final long elapsedNanos) {
                events.add("initSuccess");
            }

            @Override
            public void onInvokeStart() {
                events.add("invokeStart");
            }

            @Override
            public void onInvokeComplete(final long elapsedNanos) {
                events.add("invokeComplete");
            }
        };

        final ServerlessFunctionLifecycle<String, String> lifecycle = new ServerlessFunctionLifecycle<>(
                () -> input -> input, telemetry, Duration.ofSeconds(5));
        lifecycle.handle("x");
        lifecycle.handle("y");

        assertEquals(
                List.of("initStart", "initSuccess", "invokeStart", "invokeComplete", "invokeStart", "invokeComplete"),
                events);
    }
}
