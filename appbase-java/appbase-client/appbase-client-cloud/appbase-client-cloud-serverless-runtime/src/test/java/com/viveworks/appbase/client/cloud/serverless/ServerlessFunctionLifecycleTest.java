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
import java.util.Set;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerlessFunctionLifecycleTest {

    @Test
    @Timeout(10)
    void concurrentFirstInvoke_initializesExactlyOnce() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final CountDownLatch releaseInit = new CountDownLatch(1);
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    factoryCalls.incrementAndGet();
                    try {
                        releaseInit.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return input -> "handled:" + input;
                })
                .build();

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
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    factoryCalls.incrementAndGet();
                    return input -> "ok:" + input;
                })
                .build();

        assertEquals("ok:a", lifecycle.handle("a"));
        assertEquals("ok:b", lifecycle.handle("b"));
        assertEquals("ok:c", lifecycle.handle("c"));

        assertEquals(1, factoryCalls.get(), "a successful init must be cached, not repeated on later warm invocations");
    }

    @Test
    void failedInitialization_isNotCached_andRetries() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    if (factoryCalls.incrementAndGet() == 1) {
                        throw new IllegalStateException("cold start dependency unavailable");
                    }
                    return input -> "recovered:" + input;
                })
                .build();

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
        final ServerlessFunctionLifecycle<String, String> lifecycle =
                ServerlessFunctionLifecycle.<String, String>builder().functionFactory(() -> null).build();

        final FunctionBootstrapException ex = assertThrows(FunctionBootstrapException.class,
                () -> lifecycle.handle("anything"));
        assertTrue(ex.getMessage().contains("failing closed"));
    }

    @Test
    void failClosedBootstrapSelection_unresolvableHandlerFailsClosedNotSilently() {
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    throw new ClassCastException("configured handler class could not be instantiated");
                })
                .build();

        final FunctionBootstrapException ex = assertThrows(FunctionBootstrapException.class,
                () -> lifecycle.handle("anything"));
        assertTrue(ex.getCause() instanceof ClassCastException);
    }

    @Test
    void failClosedBootstrapSelection_missingFunctionFactoryFailsClosed() {
        final IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ServerlessFunctionLifecycle.builder().build());
        assertTrue(ex.getMessage().contains("functionFactory"));
    }

    @Test
    @Timeout(10)
    @SuppressWarnings("checkstyle:IllegalCatch")
    void cancellation_interruptedWaiterThrowsAndRestoresInterruptFlag() throws Exception {
        final CountDownLatch waiterBlocked = new CountDownLatch(1);
        final CountDownLatch releaseInit = new CountDownLatch(1);
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    try {
                        releaseInit.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return input -> input;
                })
                .build();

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
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> input -> {
                    invocations.incrementAndGet();
                    return input;
                })
                .build();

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
                ServerlessFunctionLifecycle.<String, String>builder().functionFactory(ClosingFunction::new).build();
        lifecycle.handle("warm it up");
        lifecycle.close();

        assertEquals(1, closeCalls.get());
    }

    @Test
    void close_isNoOpWhenNeverInitialized() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    factoryCalls.incrementAndGet();
                    return input -> input;
                })
                .build();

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

        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(HangingFunction::new)
                .closeTimeout(Duration.ofMillis(200))
                .build();
        assertThrows(Exception.class, () -> {
            lifecycle.handle("warm it up");
            lifecycle.close();
        });
    }

    @Test
    @Timeout(10)
    @SuppressWarnings("checkstyle:IllegalCatch")
    void close_duringInFlightInitialization_waitsClosesTheEventualDelegateAndPreventsASecondInit() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final AtomicInteger closeCalls = new AtomicInteger();
        final CountDownLatch factoryEntered = new CountDownLatch(1);
        final CountDownLatch releaseFactory = new CountDownLatch(1);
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

        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    factoryCalls.incrementAndGet();
                    factoryEntered.countDown();
                    try {
                        releaseFactory.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return new ClosingFunction();
                })
                .closeTimeout(Duration.ofSeconds(5))
                .build();

        final AtomicReference<String> handleResult = new AtomicReference<>();
        final AtomicReference<Exception> handleFailure = new AtomicReference<>();
        final Thread invoker = new Thread(() -> {
            try {
                handleResult.set(lifecycle.handle("warm it up"));
            } catch (Exception invocationFailure) {
                handleFailure.set(invocationFailure);
            }
        });
        invoker.start();
        assertTrue(factoryEntered.await(5, TimeUnit.SECONDS), "initialization must have started");

        final AtomicReference<IOException> closeFailure = new AtomicReference<>();
        final Thread closer = new Thread(() -> {
            try {
                lifecycle.close();
            } catch (IOException closeFailureCaught) {
                closeFailure.set(closeFailureCaught);
            }
        });
        closer.start();
        // Bias scheduling so close() reaches its wait on the still-in-flight future before the
        // factory is released -- the same justified, non-correctness-affecting technique the
        // concurrentFirstInvoke_initializesExactlyOnce test above already uses.
        Thread.sleep(100);
        releaseFactory.countDown();

        invoker.join(5_000);
        closer.join(5_000);

        assertFalse(invoker.isAlive());
        assertFalse(closer.isAlive());
        assertNull(handleFailure.get(), "the in-flight invocation must still complete normally");
        assertEquals("warm it up", handleResult.get());
        assertEquals(1, factoryCalls.get(), "close() racing initialization must not trigger a second bootstrap");
        assertEquals(1, closeCalls.get(), "the delegate that initialization eventually produced must be closed, not leaked");
        assertNull(closeFailure.get());

        final IllegalStateException afterClose = assertThrows(IllegalStateException.class,
                () -> lifecycle.handle("after close"));
        assertTrue(afterClose.getMessage().contains("closed"));
    }

    @Test
    @Timeout(10)
    void close_winningAdmissionRaceBeforeAnyInitStarted_rejectsTheHandlerThatLost() throws Exception {
        // Forces the exact ordering the H2 finding described: closure must have already won the
        // single admission slot *before* any initialization was ever admitted, so this proves the
        // handler side of that race -- not the different, already-covered race where close() has
        // to wait out an initialization that got admitted first (see the test above).
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    factoryCalls.incrementAndGet();
                    return input -> input;
                })
                .build();

        lifecycle.close();

        final IllegalStateException afterClose = assertThrows(IllegalStateException.class,
                () -> lifecycle.handle("too late"));
        assertTrue(afterClose.getMessage().contains("closed"));
        assertEquals(0, factoryCalls.get(),
                "closure already won the only admission slot -- the bootstrap factory must never run");

        // close() itself must also stay idempotent against this terminal state.
        lifecycle.close();
    }

    @Test
    @Timeout(20)
    void close_stressedAgainstConcurrentFirstHandle_neverLeaksOrDoubleBootstraps() throws Exception {
        // Complements the deterministic test above with genuine, unbiased concurrent scheduling:
        // many fresh lifecycles, each racing one handler thread against one closer thread with no
        // sleep bias at all, so real JVM/OS scheduling -- not a hand-picked ordering -- decides who
        // reaches the single admission slot first. Whichever order the scheduler produces, the
        // invariant below must hold every time: the bootstrap factory never runs more than once,
        // and a handler that is rejected as closed never caused a bootstrap to run.
        final int iterations = 300;
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < iterations; i++) {
                final int iteration = i;
                final AtomicInteger factoryCalls = new AtomicInteger();
                final CountDownLatch start = new CountDownLatch(1);
                final ServerlessFunctionLifecycle<String, String> lifecycle =
                        ServerlessFunctionLifecycle.<String, String>builder()
                                .functionFactory(() -> {
                                    factoryCalls.incrementAndGet();
                                    return input -> input;
                                })
                                .build();

                final Future<Object> handlerOutcome = pool.submit(() -> {
                    start.await();
                    try {
                        return lifecycle.handle("race " + iteration);
                    } catch (IllegalStateException rejectedAsClosed) {
                        return rejectedAsClosed;
                    }
                });
                final Future<Object> closerOutcome = pool.submit(() -> {
                    start.await();
                    lifecycle.close();
                    return null;
                });
                start.countDown();

                final Object handlerResult = handlerOutcome.get(5, TimeUnit.SECONDS);
                closerOutcome.get(5, TimeUnit.SECONDS);

                assertTrue(factoryCalls.get() == 0 || factoryCalls.get() == 1,
                        "iteration " + iteration + ": the bootstrap factory ran " + factoryCalls.get() + " times");
                if (factoryCalls.get() == 0) {
                    assertTrue(handlerResult instanceof IllegalStateException,
                            "iteration " + iteration + ": no bootstrap ran, so the handler must have been " +
                            "rejected as closed");
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void close_separateLifecyclesAreIndependent() throws Exception {
        final ServerlessFunctionLifecycle<String, String> configA =
                ServerlessFunctionLifecycle.<String, String>builder().functionFactory(() -> input -> "A:" + input).build();
        final ServerlessFunctionLifecycle<String, String> configB =
                ServerlessFunctionLifecycle.<String, String>builder().functionFactory(() -> input -> "B:" + input).build();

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

        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> input -> input)
                .telemetry(telemetry)
                .closeTimeout(Duration.ofSeconds(5))
                .build();
        lifecycle.handle("x");
        lifecycle.handle("y");

        assertEquals(
                List.of("initStart", "initSuccess", "invokeStart", "invokeComplete", "invokeStart", "invokeComplete"),
                events);
    }

    /**
     * {@link FunctionTelemetry} whose named hooks throw a {@link RuntimeException}, for proving
     * every phase contains a faulty telemetry implementation rather than being poisoned by it.
     */
    private static final class ThrowingTelemetry implements FunctionTelemetry {
        private final Set<String> throwingHooks;

        ThrowingTelemetry(final String... hooks) {
            this.throwingHooks = Set.of(hooks);
        }

        private void maybeThrow(final String hook) {
            if (throwingHooks.contains(hook)) {
                throw new RuntimeException("telemetry failure: " + hook);
            }
        }

        @Override
        public void onInitStart() {
            maybeThrow("onInitStart");
        }

        @Override
        public void onInitSuccess(final long elapsedNanos) {
            maybeThrow("onInitSuccess");
        }

        @Override
        public void onInitFailure(final Throwable cause) {
            maybeThrow("onInitFailure");
        }

        @Override
        public void onInvokeStart() {
            maybeThrow("onInvokeStart");
        }

        @Override
        public void onInvokeComplete(final long elapsedNanos) {
            maybeThrow("onInvokeComplete");
        }

        @Override
        public void onInvokeFailure(final Throwable cause) {
            maybeThrow("onInvokeFailure");
        }
    }

    @Test
    void telemetryFailure_onInitStart_doesNotPreventSuccessfulInitOrCaching() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    factoryCalls.incrementAndGet();
                    return input -> "ok:" + input;
                })
                .telemetry(new ThrowingTelemetry("onInitStart"))
                .build();

        assertEquals("ok:x", lifecycle.handle("x"));
        assertEquals("ok:y", lifecycle.handle("y"));
        assertEquals(1, factoryCalls.get(), "a throwing onInitStart must not prevent caching the successful result");
    }

    @Test
    void telemetryFailure_onInitSuccess_doesNotFailTheFirstCaller() throws Exception {
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> input -> "ok:" + input)
                .telemetry(new ThrowingTelemetry("onInitSuccess"))
                .build();

        assertEquals("ok:x", lifecycle.handle("x"),
                "a throwing onInitSuccess must not make the first, successfully-initialized caller fail");
    }

    @Test
    void telemetryFailure_onInitFailure_stillResetsForRetry() throws Exception {
        final AtomicInteger factoryCalls = new AtomicInteger();
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> {
                    if (factoryCalls.incrementAndGet() == 1) {
                        throw new IllegalStateException("cold start dependency unavailable");
                    }
                    return input -> "recovered:" + input;
                })
                .telemetry(new ThrowingTelemetry("onInitFailure"))
                .build();

        final FunctionBootstrapException first = assertThrows(FunctionBootstrapException.class,
                () -> lifecycle.handle("first"));
        assertTrue(first.getCause() instanceof IllegalStateException,
                "the real bootstrap failure must propagate, not the telemetry hook's own failure");

        assertEquals("recovered:second", lifecycle.handle("second"),
                "a throwing onInitFailure must not leave the lifecycle wedged -- retry must still happen");
        assertEquals(2, factoryCalls.get());
    }

    @Test
    void telemetryFailure_onInvokeStart_doesNotPreventInvocation() throws Exception {
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> input -> "ok:" + input)
                .telemetry(new ThrowingTelemetry("onInvokeStart"))
                .build();

        assertEquals("ok:x", lifecycle.handle("x"));
    }

    @Test
    void telemetryFailure_onInvokeComplete_doesNotReplaceTheSuccessfulResult() throws Exception {
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> input -> "ok:" + input)
                .telemetry(new ThrowingTelemetry("onInvokeComplete"))
                .build();

        assertEquals("ok:x", lifecycle.handle("x"),
                "a throwing onInvokeComplete must not replace the handler's own successful result");
    }

    @Test
    void telemetryFailure_onInvokeFailure_doesNotReplaceTheOriginalHandlerFailure() {
        final ServerlessFunctionLifecycle<String, String> lifecycle = ServerlessFunctionLifecycle.<String, String>builder()
                .functionFactory(() -> input -> {
                    throw new IllegalArgumentException("real handler failure");
                })
                .telemetry(new ThrowingTelemetry("onInvokeFailure"))
                .build();

        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> lifecycle.handle("x"));
        assertEquals("real handler failure", ex.getMessage(),
                "the original handler failure must propagate, not the telemetry hook's own failure");
    }
}
