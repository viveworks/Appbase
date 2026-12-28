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

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Container-free bootstrap lifecycle for one {@link AppbaseFunction}: lazy, concurrency-safe,
 * one-time initialization on first invocation, cached only on success, reused across warm
 * invocations, with a bounded {@link #close()}.
 *
 * <p>Minimizing eager initialization matters here specifically because serverless cold starts are
 * billed and measured; this class never touches {@code factory} until the first {@link
 * #handle(Object)} call, and never more than once per successful cold start.
 *
 * @author Navaneeth Mysore G
 * @param <I> the provider-neutral request model
 * @param <O> the provider-neutral response model
 * @since 2.0.0
 */
public final class ServerlessFunctionLifecycle<I, O> implements Closeable {

    private static final Duration DEFAULT_CLOSE_TIMEOUT = Duration.ofSeconds(10);

    private final Supplier<? extends AppbaseFunction<I, O>> factory;
    private final FunctionTelemetry telemetry;
    private final Duration closeTimeout;
    private final AtomicReference<CompletableFuture<AppbaseFunction<I, O>>> delegateRef =
            new AtomicReference<>();

    public ServerlessFunctionLifecycle(final Supplier<? extends AppbaseFunction<I, O>> factory) {
        this(factory, FunctionTelemetry.NOOP, DEFAULT_CLOSE_TIMEOUT);
    }

    public ServerlessFunctionLifecycle(final Supplier<? extends AppbaseFunction<I, O>> factory,
                                        final FunctionTelemetry telemetry,
                                        final Duration closeTimeout)
    {
        this.factory = Objects.requireNonNull(factory, "factory");
        this.telemetry = telemetry == null ? FunctionTelemetry.NOOP : telemetry;
        this.closeTimeout = Objects.requireNonNull(closeTimeout, "closeTimeout");
    }

    /**
     * Invokes the delegate with no deadline.
     *
     * @param input the provider-neutral request model
     * @return the provider-neutral response model
     * @throws Exception the mapped failure, if the delegate call fails
     */
    public O handle(final I input) throws Exception {
        return handle(input, null);
    }

    /**
     * Invokes the delegate, failing closed with {@link FunctionDeadlineExceededException} if
     * {@code deadline} has already passed. Pass {@code null} when the caller owns no deadline.
     *
     * @param input the provider-neutral request model
     * @param deadline the latest instant the delegate may still be invoked at, or {@code null}
     *     when the caller owns no deadline
     * @return the provider-neutral response model
     * @throws FunctionDeadlineExceededException if {@code deadline} has already passed
     * @throws Exception the mapped failure, if the delegate call fails
     */
    @SuppressWarnings("checkstyle:IllegalCatch")
    public O handle(final I input, final Instant deadline) throws Exception {
        if (deadline != null) {
            final Instant now = Instant.now();
            if (now.isAfter(deadline)) {
                throw new FunctionDeadlineExceededException(deadline, now);
            }
        }
        final AppbaseFunction<I, O> delegate = delegateOrInit();
        telemetry.onInvokeStart();
        final long start = System.nanoTime();
        try {
            final O result = delegate.handle(input);
            telemetry.onInvokeComplete(System.nanoTime() - start);
            return result;
        } catch (Exception invocationFailure) {
            telemetry.onInvokeFailure(invocationFailure);
            throw invocationFailure;
        }
    }

    /**
     * Returns the one, lazily-created delegate, electing exactly one caller among any number of
     * concurrent first callers to run {@code factory.get()}. A failed attempt is never cached: it
     * is reset so the next call retries bootstrap from scratch, which is why this never leaves a
     * poisoned function permanently wedged after a transient cold-start failure.
     */
    private AppbaseFunction<I, O> delegateOrInit() {
        while (true) {
            final CompletableFuture<AppbaseFunction<I, O>> existing = delegateRef.get();
            if (existing == null) {
                final CompletableFuture<AppbaseFunction<I, O>> candidate = new CompletableFuture<>();
                if (delegateRef.compareAndSet(null, candidate)) {
                    initializeOnce(candidate);
                    return awaitDelegate(candidate);
                }
                // Lost the race. Re-read rather than trust delegateRef is still non-null here: the
                // winner's own init may already have failed and reset it back to null between its
                // successful CAS and this read, which would otherwise hand awaitDelegate a null
                // future. Looping back re-evaluates from scratch instead.
                continue;
            }
            return awaitDelegate(existing);
        }
    }

    @SuppressWarnings("checkstyle:IllegalCatch")
    private void initializeOnce(final CompletableFuture<AppbaseFunction<I, O>> target) {
        telemetry.onInitStart();
        final long start = System.nanoTime();
        try {
            final AppbaseFunction<I, O> instance = factory.get();
            if (Thread.currentThread().isInterrupted()) {
                // The factory may have caught its own InterruptedException and returned a value
                // anyway (restoring the flag per convention); a result produced during a requested
                // cancellation is never trustworthy enough to cache, so this fails closed exactly
                // like a thrown exception would, instead of handing back a function built on top
                // of a bootstrap that was told to stop partway through.
                throw new FunctionBootstrapException(
                        "Bootstrap initialization was interrupted -- failing closed", null);
            }
            if (instance == null) {
                throw new FunctionBootstrapException(
                        "Bootstrap factory returned null -- failing closed", null);
            }
            target.complete(instance);
            telemetry.onInitSuccess(System.nanoTime() - start);
        } catch (Throwable initFailure) {
            final FunctionBootstrapException bootstrapFailure = initFailure instanceof FunctionBootstrapException ?
                    (FunctionBootstrapException) initFailure :
                    new FunctionBootstrapException(
                            "Bootstrap initialization failed -- failing closed", initFailure);
            telemetry.onInitFailure(bootstrapFailure);
            target.completeExceptionally(bootstrapFailure);
            // Don't cache the failure: let the next invocation retry bootstrap from a clean slate.
            delegateRef.compareAndSet(target, null);
        }
    }

    private AppbaseFunction<I, O> awaitDelegate(final CompletableFuture<AppbaseFunction<I, O>> future) {
        try {
            return future.get();
        } catch (ExecutionException executionFailure) {
            final Throwable cause = executionFailure.getCause();
            if (cause instanceof FunctionBootstrapException) {
                throw (FunctionBootstrapException) cause;
            }
            throw new FunctionBootstrapException("Bootstrap initialization failed -- failing closed", cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new FunctionBootstrapException("Interrupted while waiting for bootstrap", interrupted);
        }
    }

    /**
     * Closes the delegate, if it both finished initializing successfully and implements {@link
     * Closeable}, bounded by the configured close timeout. Never calls {@code factory} again, and
     * never blocks past the bound even if the delegate's own close hangs.
     *
     * @throws IOException if the delegate's own close fails, hangs past the bound, or is
     *     interrupted
     */
    @Override
    public void close() throws IOException {
        final CompletableFuture<AppbaseFunction<I, O>> existing = delegateRef.getAndSet(null);
        if (existing == null || !existing.isDone() || existing.isCompletedExceptionally()) {
            return;
        }
        final AppbaseFunction<I, O> delegate;
        try {
            delegate = existing.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return;
        } catch (ExecutionException executionFailure) {
            // Already-failed futures are never left cached by initializeOnce(); defensive only.
            return;
        }
        if (delegate instanceof Closeable) {
            boundedClose((Closeable) delegate);
        }
    }

    private void boundedClose(final Closeable delegate) throws IOException {
        final CompletableFuture<Void> closeTask = CompletableFuture.runAsync(() -> {
            try {
                delegate.close();
            } catch (IOException closeFailure) {
                throw new UncheckedIOException(closeFailure);
            }
        });
        try {
            closeTask.get(closeTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timedOut) {
            throw new IOException("close() exceeded bound of " + closeTimeout, timedOut);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("close() interrupted before the bound of " + closeTimeout, interrupted);
        } catch (ExecutionException executionFailure) {
            final Throwable cause = executionFailure.getCause();
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            throw new IOException("close() failed", cause);
        }
    }
}
