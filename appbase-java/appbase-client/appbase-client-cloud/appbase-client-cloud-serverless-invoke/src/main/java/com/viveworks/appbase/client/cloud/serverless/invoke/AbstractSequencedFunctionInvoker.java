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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import com.viveworks.appbase.core.AppbaseRuntimeException;
import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The N01 shared contract kit's structural half: a {@link FunctionInvoker} base that fixes, by
 * construction rather than by convention, the exact three-stage sequencing the merged Plan
 * requires of every leaf -- {@link #authorize} runs, then {@link #lookupClient}, then {@link
 * #dispatch}, never any other order, and never two of these concurrently for the same call. A
 * leaf (N02 Lambda, N03 Cloud Functions, N04 Azure Functions) implements only the three abstract
 * stages; it cannot implement {@link #invoke} itself ({@code invoke} is {@code final} here), so it
 * cannot accidentally reorder, skip, or race them.
 *
 * <p><b>Authorization before lookup.</b> {@link #authorize} is always subscribed, and always
 * completes (successfully or with a failure), strictly before {@link #lookupClient} is even
 * constructed; the same holds between {@link #lookupClient} and {@link #dispatch}. If {@link
 * #authorize} or {@link #lookupClient} yields a failure, the stages after it never run at all --
 * not merely "are not expected to run" -- and the call resolves to {@link
 * InvokeResult#notDispatched}.
 *
 * <p><b>Default no-retry, and why a pre-dispatch failure is the one safely retriable case.</b>
 * This class calls {@link #dispatch} at most once per {@link #invoke} call; nothing here retries
 * it. That is what makes the merged Plan's one retry exception sound: because {@link #dispatch}
 * provably never ran for any {@link InvokeResult#notDispatched} outcome, a caller that chooses to
 * retry such an outcome cannot have caused two provider-side attempts from this one invoker call
 * -- the second attempt is the first one that ever reaches the provider. Once {@link #dispatch}
 * has run, this type makes no claim either way about a second attempt's safety; that is the
 * caller-supplied-idempotency-key case the merged Plan separately describes, not something this
 * class decides on a leaf's behalf. This is a structural guarantee, not merely a documented one:
 * {@link #dispatch} returns a {@link DispatchOutcome}, whose own public factories admit only
 * {@link DispatchState#ACCEPTED}, {@link DispatchState#COMPLETED}, or {@link
 * DispatchState#OUTCOME_UNKNOWN} -- a leaf cannot construct one claiming {@link
 * DispatchState#NOT_DISPATCHED} after the provider call has run, because {@link DispatchOutcome}
 * has no factory for it. {@link #dispatch} never decides this invoker's no-retry policy itself;
 * whatever retry the provider manages internally after accepting a request (for example, a
 * provider's own asynchronous-invocation retry) is outside this class's control either way, and
 * is distinct from -- not an instance of -- the retry this javadoc describes, which is about
 * whether *this invoker's own code* calls {@link #dispatch} again.
 *
 * <p><b>Cancellation versus timeout (see {@link FunctionInvoker} for the full distinction).</b>
 * A true Reactor cancellation of the returned {@link Mono} never delivers any terminal signal to
 * the now-gone subscriber, before or after {@link #dispatch}, so this class cannot "resolve to" a
 * state the cancelled caller will ever observe. What it does instead: if cancellation reaches this
 * class before {@link #dispatch} was ever subscribed, nothing provider-side happened and there is
 * nothing ambiguous to record. If cancellation reaches this class after {@link #dispatch} was
 * subscribed -- dispatch may or may not have reached the provider -- this ambiguity is recorded
 * mandatorily, by this class itself, in {@link #possibleOutcomeUnknownFromCancellationCount()};
 * {@link #auditPossibleDispatchDuringCancellation} also runs at the same moment, specifically
 * because the library itself has no subscriber left to report {@link
 * InvokeResult#outcomeUnknown} to, but that hook is additive -- a leaf's own telemetry/audit
 * channel, following the same no-raw-payload, no-raw-cause-message sanitization discipline the
 * rest of this package follows -- never a requirement for the ambiguity itself to be recorded; a
 * leaf that never overrides it (the default implementation does nothing) still leaves the count
 * correctly incremented. A caller-applied timeout is different: it is
 * observable, not silent, and {@link #invokeWithTimeout} is the reusable mechanism that maps it to
 * {@link InvokeResult#notDispatched} or {@link InvokeResult#outcomeUnknown} using this class's own
 * internal dispatch-phase state, independent of whether a leaf overrides the cancellation hook.
 *
 * <p><b>Idempotency-key propagation prerequisite.</b> {@link #dispatch} always receives the exact
 * same {@link Payload} instance {@link #invoke} was called with (never a copy), so a leaf's own
 * {@link #dispatch} can always read {@link Payload#getIdempotencyKey()} and propagate it; this
 * class does not itself decide if or how a provider deduplicates it, which is each leaf's own
 * provider-specific task (N02-N04).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public abstract class AbstractSequencedFunctionInvoker implements FunctionInvoker {

    private final AtomicInteger possibleOutcomeUnknownFromCancellationCount = new AtomicInteger();

    @Override
    public final Mono<InvokeResult> invoke(final FunctionRef ref, final Payload payload) {
        AppbaseUtil.notNull(ref, "ref");
        AppbaseUtil.notNull(payload, "payload");
        return sequencedInvoke(ref, payload, null);
    }

    /**
     * The reusable phase/outcome mechanism {@link FunctionInvoker}'s own javadoc describes as "the
     * caller's own wrapper": applies {@code timeout} to {@link #invoke}, and maps a resulting
     * {@link TimeoutException} to an observable {@link InvokeResult} instead of leaving a raw
     * reactive error for the caller to interpret unaided -- {@link InvokeResult#notDispatched} if
     * {@link #dispatch} had not yet started when the timeout fired, {@link
     * InvokeResult#outcomeUnknown} if it had. The decision is made from this class's own internal
     * dispatch-phase state, not from a leaf's own telemetry or any override of {@link
     * #auditPossibleDispatchDuringCancellation}; a leaf that never overrides that default no-op
     * hook still gets a correctly mapped {@link InvokeResult} from this method. Does not change
     * {@link #invoke}'s own two-argument contract -- this is an additive convenience, never
     * required, that a caller may use instead of composing {@code Mono.timeout} by hand.
     *
     * @param ref the function reference to invoke
     * @param payload the payload to invoke it with
     * @param timeout the maximum duration to wait before mapping an overrun to an {@link
     *         InvokeResult} as described above
     * @return a {@link Mono} resolving to exactly one {@link InvokeResult}, never erroring with a
     *         {@link TimeoutException} itself
     */
    public final Mono<InvokeResult> invokeWithTimeout(
            final FunctionRef ref, final Payload payload, final Duration timeout)
    {
        AppbaseUtil.notNull(ref, "ref");
        AppbaseUtil.notNull(payload, "payload");
        AppbaseUtil.notNull(timeout, "timeout");
        return Mono.defer(() -> {
            final AtomicBoolean dispatchStarted = new AtomicBoolean(false);
            return sequencedInvoke(ref, payload, dispatchStarted)
                    .timeout(timeout)
                    .onErrorResume(TimeoutException.class, e -> Mono.just(dispatchStarted.get() ?
                            InvokeResult.outcomeUnknown(null) :
                            InvokeResult.notDispatched(FunctionInvocationException.forFunction("invoke", ref, e))));
        });
    }

    /**
     * The shared sequencing core {@link #invoke} and {@link #invokeWithTimeout} both build on.
     *
     * @param dispatchStarted if non-null, set exactly once, immediately before {@link #dispatch}
     *         is subscribed -- never before, never if {@link #dispatch} is never reached
     */
    private Mono<InvokeResult> sequencedInvoke(
            final FunctionRef ref, final Payload payload, final AtomicBoolean dispatchStarted)
    {
        // Mono.defer at every stage, including this outermost one: authorize() itself must not
        // run before subscription either, the same "not eagerly on assembly" contract
        // FunctionInvoker's own javadoc documents for invoke() as a whole.
        return Mono.defer(() -> authorize(ref, payload)
                .flatMap(failure -> Mono.just(InvokeResult.notDispatched(failure)))
                .switchIfEmpty(Mono.defer(() -> lookupClient(ref, payload)
                        .flatMap(failure -> Mono.just(InvokeResult.notDispatched(failure)))
                        .switchIfEmpty(Mono.defer(() -> {
                            if (dispatchStarted != null) {
                                dispatchStarted.set(true);
                            }
                            return dispatch(ref, payload)
                                    .map(DispatchOutcome::toInvokeResult)
                                    .switchIfEmpty(Mono.error(() -> new AppbaseRuntimeException(
                                            "dispatch() completed without emitting a DispatchOutcome, " +
                                                    "violating FunctionInvoker's exactly-one-result contract")))
                                    .doOnCancel(() -> {
                                        possibleOutcomeUnknownFromCancellationCount.incrementAndGet();
                                        auditPossibleDispatchDuringCancellation(ref, payload);
                                    });
                        })))));
    }

    /**
     * How many times a true cancellation has reached this instance after {@link #dispatch} was
     * subscribed. Incremented by this class itself, unconditionally, every time -- this is the
     * reusable kit's own mandatory record of the {@link InvokeResult#outcomeUnknown} ambiguity a
     * true cancellation can never otherwise deliver, independent of whatever {@link
     * #auditPossibleDispatchDuringCancellation} does: a leaf that never overrides that hook (its
     * default implementation remains a no-op, for a leaf's own additional telemetry channel only)
     * still leaves this count correctly incremented, because incrementing it is not that hook's
     * responsibility to begin with.
     *
     * @return the number of true post-dispatch cancellations this instance has recorded
     */
    public final int possibleOutcomeUnknownFromCancellationCount() {
        return possibleOutcomeUnknownFromCancellationCount.get();
    }

    /**
     * Runs first, always to completion, before {@link #lookupClient} is even constructed.
     *
     * @param ref the function reference {@link #invoke} was called with
     * @param payload the payload {@link #invoke} was called with
     * @return a {@link Mono} emitting the authorization failure if it failed, or completing empty
     *         if it succeeded and {@link #lookupClient} should run next
     */
    protected abstract Mono<FunctionInvocationException> authorize(FunctionRef ref, Payload payload);

    /**
     * Runs only after {@link #authorize} completed empty (succeeded), always to completion before
     * {@link #dispatch} is even constructed. Resolving the concrete provider client (account/
     * region/function-name or equivalent) is itself a network operation for most leaves, so a
     * failure here -- unlike an {@link #authorize} rejection, which is a logical decision, not a
     * connectivity one -- is the merged Plan's "proven pre-dispatch transport failure: nothing was
     * sent" retry exception in its most literal form.
     *
     * @param ref the function reference {@link #invoke} was called with
     * @param payload the payload {@link #invoke} was called with
     * @return a {@link Mono} emitting the client-lookup failure if it failed, or completing empty
     *         if it succeeded and {@link #dispatch} should run next
     */
    protected abstract Mono<FunctionInvocationException> lookupClient(FunctionRef ref, Payload payload);

    /**
     * Runs only after both {@link #authorize} and {@link #lookupClient} completed empty
     * (succeeded). Performs the real provider dispatch; called at most once per {@link #invoke}
     * call. The return type itself enforces the state boundary: a {@link DispatchOutcome} can
     * never claim {@link DispatchState#NOT_DISPATCHED}, so this method cannot contradict the
     * guarantee that a {@link DispatchState#NOT_DISPATCHED} outcome always means the provider was
     * never called. Whatever retry a provider manages internally while servicing one real call
     * (for example, a provider SDK's own transport-level retry) happens entirely inside this one
     * invocation of this method; it is invisible to, and never counted against, this class's own
     * at-most-once-per-{@link #invoke}-call policy.
     *
     * <p>Must resolve to exactly one {@link DispatchOutcome}, matching {@link FunctionInvoker
     * #invoke}'s own documented contract: a {@link Mono} that completes empty is a programming-
     * contract violation this class turns into an error rather than silently propagating an empty
     * result (an implementation that intends ambiguity must emit {@link
     * DispatchOutcome#outcomeUnknown}, never complete without a value), and a {@link Mono} that
     * errors propagates that error as {@link #invoke}'s own error signal unchanged -- also
     * consistent with the interface's "only erroring for a programming-contract violation"
     * allowance, since a normal provider/transport failure belongs in a {@link DispatchOutcome}
     * (via {@link DispatchOutcome#completedWithFailure} or {@link DispatchOutcome#outcomeUnknown}),
     * not in the reactive error channel.
     *
     * @param ref the function reference {@link #invoke} was called with
     * @param payload the exact payload instance {@link #invoke} was called with
     * @return a {@link Mono} resolving to exactly one dispatch outcome
     */
    protected abstract Mono<DispatchOutcome> dispatch(FunctionRef ref, Payload payload);

    /**
     * Runs when the caller cancels after {@link #dispatch} was subscribed, so the library itself
     * has no subscriber left to report {@link InvokeResult#outcomeUnknown} to. {@link
     * #possibleOutcomeUnknownFromCancellationCount()} already records this ambiguity
     * unconditionally, regardless of what this method does; overriding it is for a leaf's own
     * additional telemetry/audit channel only, never a requirement for the ambiguity itself to be
     * recorded. The default implementation does nothing. An override must never echo a raw {@link
     * Payload} body, a raw metadata value, or a cause's own message.
     *
     * @param ref the function reference {@link #invoke} was called with
     * @param payload the payload {@link #invoke} was called with
     */
    protected void auditPossibleDispatchDuringCancellation(final FunctionRef ref, final Payload payload) {
    }
}
