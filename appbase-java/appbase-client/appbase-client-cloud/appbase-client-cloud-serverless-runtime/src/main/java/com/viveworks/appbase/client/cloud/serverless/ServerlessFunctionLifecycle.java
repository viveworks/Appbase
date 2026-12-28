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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * billed and measured; this class never touches the bootstrap factory until the first {@link
 * #handle(Object)} call, and never more than once per successful cold start.
 *
 * <p>Construct only via {@link #builder()} -- the managed-instance builder is the single supported
 * path, used directly or through {@link ServerlessFunctionServiceFactory}'s real
 * {@code appbase-bootstrap-core} selection/configuration path.
 *
 * @author Navaneeth Mysore G
 * @param <I> the provider-neutral request model
 * @param <O> the provider-neutral response model
 * @since 2.0.0
 */
public final class ServerlessFunctionLifecycle<I, O> implements Closeable {

    private static final Logger LOG = LoggerFactory.getLogger(ServerlessFunctionLifecycle.class);

    private static final Duration DEFAULT_CLOSE_TIMEOUT = Duration.ofSeconds(10);

    private final Supplier<? extends AppbaseFunction<I, O>> factory;
    private final FunctionTelemetry telemetry;
    private final Duration closeTimeout;
    private final AtomicReference<CompletableFuture<AppbaseFunction<I, O>>> delegateRef =
            new AtomicReference<>();
    private volatile boolean closed;

    private ServerlessFunctionLifecycle(final Supplier<? extends AppbaseFunction<I, O>> factory,
                                         final FunctionTelemetry telemetry,
                                         final Duration closeTimeout)
    {
        this.factory = Objects.requireNonNull(factory, "factory");
        this.telemetry = telemetry == null ? FunctionTelemetry.NOOP : telemetry;
        this.closeTimeout = Objects.requireNonNull(closeTimeout, "closeTimeout");
    }

    /**
     * Returns a new managed-instance builder.
     *
     * @param <I> the provider-neutral request model
     * @param <O> the provider-neutral response model
     * @return a new builder
     */
    public static <I, O> Builder<I, O> builder() {
        return new Builder<>();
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
        safeTelemetry(telemetry::onInvokeStart);
        final long start = System.nanoTime();
        try {
            final O result = delegate.handle(input);
            safeTelemetry(() -> telemetry.onInvokeComplete(System.nanoTime() - start));
            return result;
        } catch (Exception invocationFailure) {
            safeTelemetry(() -> telemetry.onInvokeFailure(invocationFailure));
            throw invocationFailure;
        }
    }

    /**
     * Returns the one, lazily-created delegate, electing exactly one caller among any number of
     * concurrent first callers to run {@code factory.get()}. A failed attempt is never cached: it
     * is reset so the next call retries bootstrap from scratch, which is why this never leaves a
     * poisoned function permanently wedged after a transient cold-start failure. Fails closed once
     * {@link #close()} has started -- see that method's own documentation.
     */
    private AppbaseFunction<I, O> delegateOrInit() {
        if (closed) {
            throw new IllegalStateException("ServerlessFunctionLifecycle is closed");
        }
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
        safeTelemetry(telemetry::onInitStart);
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
            // State mutation (complete/reset) always happens before the telemetry hook runs, so a
            // throwing hook can never skip it -- see safeTelemetry and the H3 repair note below.
            target.complete(instance);
            final long elapsed = System.nanoTime() - start;
            safeTelemetry(() -> telemetry.onInitSuccess(elapsed));
        } catch (Throwable initFailure) {
            final FunctionBootstrapException bootstrapFailure = initFailure instanceof FunctionBootstrapException ?
                    (FunctionBootstrapException) initFailure :
                    new FunctionBootstrapException(
                            "Bootstrap initialization failed -- failing closed", initFailure);
            // Don't cache the failure: let the next invocation retry bootstrap from a clean slate.
            target.completeExceptionally(bootstrapFailure);
            delegateRef.compareAndSet(target, null);
            safeTelemetry(() -> telemetry.onInitFailure(bootstrapFailure));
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
     * Runs one telemetry hook, containing any {@link RuntimeException} it throws so a faulty
     * telemetry implementation can never poison initialization, replace a successful handler
     * result or the original handler failure, or leave a waiter hanging. Telemetry is a
     * cross-cutting side effect only; nothing else is permitted to depend on it running.
     *
     * @param hook the single telemetry call to run
     */
    @SuppressWarnings("checkstyle:IllegalCatch")
    private void safeTelemetry(final Runnable hook) {
        try {
            hook.run();
        } catch (RuntimeException telemetryFailure) {
            LOG.warn("FunctionTelemetry hook threw; lifecycle semantics are unaffected", telemetryFailure);
        }
    }

    /**
     * Closes the delegate, if it both finished initializing successfully and implements {@link
     * Closeable}, bounded by the configured close timeout. Never calls the bootstrap factory
     * again, and permanently fails closed every later {@link #handle(Object)} call.
     *
     * <p>If initialization is still in flight when this is called, this first waits up to
     * {@link #closeTimeout} for it to finish -- so the eventual delegate is never silently
     * detached and leaked, and no later call can start a second, concurrent initialization -- then
     * applies a second, independent {@link #closeTimeout} bound to the delegate's own close. The
     * two bounds are not combined into one: a slow bootstrap and a slow delegate close are
     * different failure modes, each worth its own full budget.
     *
     * @throws IOException if the delegate's own close fails, hangs past the bound, if waiting for
     *     an in-flight initialization hangs past the bound, or if either wait is interrupted
     */
    @Override
    public void close() throws IOException {
        closed = true;
        final CompletableFuture<AppbaseFunction<I, O>> existing = delegateRef.getAndSet(null);
        if (existing == null) {
            return;
        }
        final AppbaseFunction<I, O> delegate;
        try {
            delegate = existing.get(closeTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timedOut) {
            throw new IOException(
                    "close() exceeded bound of " + closeTimeout + " waiting for bootstrap to finish", timedOut);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("close() interrupted while waiting for bootstrap to finish", interrupted);
        } catch (ExecutionException executionFailure) {
            // Bootstrap itself failed; nothing was ever delegated, so there is nothing to close.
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

    /**
     * Managed-instance builder for {@link ServerlessFunctionLifecycle} -- the single supported
     * construction path, used directly or via {@link ServerlessFunctionServiceFactory}'s real
     * {@code appbase-bootstrap-core} selection/configuration path.
     *
     * @author Navaneeth Mysore G
     * @param <I> the provider-neutral request model
     * @param <O> the provider-neutral response model
     * @since 2.0.0
     */
    public static final class Builder<I, O> {

        private Supplier<? extends AppbaseFunction<I, O>> factory;
        private FunctionTelemetry telemetry = FunctionTelemetry.NOOP;
        private Duration closeTimeout = DEFAULT_CLOSE_TIMEOUT;

        private Builder() {
        }

        /**
         * Supplies the one-time bootstrap factory. Required: {@link #build()} fails closed
         * without it rather than returning an unconfigured instance.
         *
         * @param functionFactory the bootstrap factory
         * @return this builder
         */
        public Builder<I, O> functionFactory(final Supplier<? extends AppbaseFunction<I, O>> functionFactory) {
            this.factory = functionFactory;
            return this;
        }

        /**
         * Supplies telemetry hooks. Defaults to {@link FunctionTelemetry#NOOP}; passing
         * {@code null} has the same effect.
         *
         * @param telemetry the telemetry implementation, or {@code null}
         * @return this builder
         */
        public Builder<I, O> telemetry(final FunctionTelemetry telemetry) {
            this.telemetry = telemetry;
            return this;
        }

        /**
         * Supplies the bound {@link #close()} applies. Defaults to 10 seconds.
         *
         * @param closeTimeout the close bound; {@code null} restores the default
         * @return this builder
         */
        public Builder<I, O> closeTimeout(final Duration closeTimeout) {
            this.closeTimeout = closeTimeout;
            return this;
        }

        /**
         * Builds the managed instance.
         *
         * @return the new lifecycle instance
         * @throws IllegalStateException if no bootstrap factory was supplied
         */
        public ServerlessFunctionLifecycle<I, O> build() {
            if (factory == null) {
                throw new IllegalStateException(
                        "ServerlessFunctionLifecycle.builder() requires functionFactory(...) -- " +
                        "failing closed rather than returning an unconfigured instance");
            }
            return new ServerlessFunctionLifecycle<>(
                    factory, telemetry, closeTimeout == null ? DEFAULT_CLOSE_TIMEOUT : closeTimeout);
        }
    }
}
