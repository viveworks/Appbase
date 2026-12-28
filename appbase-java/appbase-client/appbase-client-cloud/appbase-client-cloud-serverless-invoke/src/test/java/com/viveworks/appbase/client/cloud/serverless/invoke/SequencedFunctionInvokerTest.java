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

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.core.AppbaseRuntimeException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dogfoods {@link AbstractSequencedFunctionInvoker} against the {@link RecordingSequencedFunctionInvoker}
 * and {@link DeduplicatingFunctionInvoker} fake boundaries, proving the N01 shared contract kit's
 * structural guarantees that a real leaf (N02-N04) will inherit unchanged by extending the same
 * base class: authorization-before-lookup ordering, every {@link DispatchState} transition {@link
 * #dispatch} can honestly produce, the exactly-one-result/normal-failure-through-{@link
 * InvokeResult} contract even when a leaf's {@code dispatch()} completes empty or errors, dispatch
 * called at most once per {@link #invoke} call (default no-retry) as distinct from whatever retry
 * a provider manages internally, a proven (not merely asserted) pre-dispatch transport retry to
 * both failure and eventual success, the idempotency target-deduplication prerequisite proven
 * against a real deduplicating (and a fail-closed non-deduplicating) fake target, a true
 * cancellation after dispatch mandatorily recorded in {@link
 * AbstractSequencedFunctionInvoker#possibleOutcomeUnknownFromCancellationCount} by the base class
 * itself regardless of whether a leaf overrides the additive audit hook, and the production {@link
 * AbstractSequencedFunctionInvoker#invokeWithTimeout} mechanism that turns a caller-applied
 * timeout into an observable {@link DispatchState#NOT_DISPATCHED} or {@link
 * DispatchState#OUTCOME_UNKNOWN} {@link InvokeResult} rather than a raw {@link TimeoutException},
 * using the base class's own internal dispatch-phase state rather than a fake-only counter.
 */
class SequencedFunctionInvokerTest {

    private static final FunctionRef REF = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
    private static final Payload PAYLOAD = new Payload(new byte[] {1, 2, 3}, Collections.emptyMap(), "idem-1");

    @Test
    void stagesRunInOrder_authorizeThenLookupClientThenDispatch() {
        final List<String> order = new ArrayList<>();
        final AbstractSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.recordingStageOrder(order, "req-1");
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .assertNext(result -> assertEquals(DispatchState.ACCEPTED, result.getState()))
                .verifyComplete();
        assertEquals(List.of("authorize", "lookupClient", "dispatch"), order);
    }

    @Test
    void authorizationFailure_neitherLookupClientNorDispatchEverRuns_resultIsNotDispatched() {
        final FunctionInvocationException failure = FunctionInvocationException.forFunction("invoke", REF, null);
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.failingAuthorization(failure);
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .assertNext(result -> {
                    assertEquals(DispatchState.NOT_DISPATCHED, result.getState());
                    assertSame(failure, result.getFailure().orElseThrow());
                })
                .verifyComplete();
        assertEquals(1, invoker.authorizeCallCount());
        assertEquals(0, invoker.lookupClientCallCount());
        assertEquals(0, invoker.dispatchCallCount(), "dispatch must never run once authorize fails");
    }

    @Test
    void clientLookupFailure_dispatchNeverRuns_butAuthorizeDidRunFirst_resultIsNotDispatched() {
        final FunctionInvocationException failure = FunctionInvocationException.forFunction("invoke", REF, null);
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.failingClientLookup(failure);
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .assertNext(result -> {
                    assertEquals(DispatchState.NOT_DISPATCHED, result.getState());
                    assertSame(failure, result.getFailure().orElseThrow());
                })
                .verifyComplete();
        assertEquals(1, invoker.authorizeCallCount(), "authorize must have run before lookupClient could fail");
        assertEquals(1, invoker.lookupClientCallCount());
        assertEquals(0, invoker.dispatchCallCount(), "dispatch must never run once lookupClient fails");
    }

    @Test
    void notDispatchedOutcomes_neverReachedDispatch_soRetryingThemCannotDoubleAttemptTheProvider() {
        // the exact safety precondition the merged Plan's "may retry a proven pre-dispatch
        // transport failure" exception relies on: see assertions above (dispatchCallCount == 0
        // for both authorize- and lookupClient-failure cases) -- this test names that invariant
        // explicitly rather than leaving it implicit in the two tests above.
        final FunctionInvocationException failure = FunctionInvocationException.forFunction("invoke", REF, null);
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.failingAuthorization(failure);
        invoker.invoke(REF, PAYLOAD).block();
        assertEquals(0, invoker.dispatchCallCount());
    }

    @Test
    void provenPreDispatchTransportRetry_bothAttemptsKeepFailing_dispatchNeverRunsEitherTime() {
        // operational proof, not just a single-call assertion: a caller that retries a
        // NOT_DISPATCHED outcome by calling invoke() again -- exactly the merged Plan's one
        // retry exception -- still never reaches dispatch, across both the original attempt and
        // the retry, because each attempt independently re-runs authorize() from scratch.
        final FunctionInvocationException failure = FunctionInvocationException.forFunction("invoke", REF, null);
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.failingAuthorization(failure);
        final InvokeResult first = invoker.invoke(REF, PAYLOAD).block();
        final InvokeResult retry = invoker.invoke(REF, PAYLOAD).block();
        assertEquals(DispatchState.NOT_DISPATCHED, first.getState());
        assertEquals(DispatchState.NOT_DISPATCHED, retry.getState());
        assertEquals(2, invoker.authorizeCallCount(), "each invoke() call re-runs authorize independently");
        assertEquals(0, invoker.dispatchCallCount(), "neither the original attempt nor the retry ever reached dispatch");
    }

    @Test
    void provenPreDispatchTransportRetry_clientLookupTransportFailureThenSuccess_dispatchRunsExactlyOnce() {
        // the retry exception's actual payoff, proven against a genuine transport boundary: the
        // failure is injected into lookupClient -- resolving the concrete provider client is a
        // network operation for most leaves, unlike authorize, which is a logical decision and
        // proves nothing about transport. Once dispatch() starts, DispatchOutcome structurally
        // forbids claiming NOT_DISPATCHED, so this retry exception can only ever be established
        // pre-dispatch, exactly where this test injects the failure. Fails once, then the same
        // target succeeds; dispatch still runs exactly once in total -- never on the failed
        // attempt, exactly once on the retry that reached it.
        final AtomicInteger attempts = new AtomicInteger();
        final FunctionInvocationException transportFailure = FunctionInvocationException.forFunction("invoke", REF, null);
        final RecordingSequencedFunctionInvoker invoker = new RecordingSequencedFunctionInvoker(
                Mono::empty,
                () -> attempts.getAndIncrement() == 0 ? Mono.just(transportFailure) : Mono.empty(),
                () -> Mono.just(DispatchOutcome.accepted("req-1")),
                null);
        final InvokeResult firstAttempt = invoker.invoke(REF, PAYLOAD).block();
        final InvokeResult retry = invoker.invoke(REF, PAYLOAD).block();
        assertEquals(DispatchState.NOT_DISPATCHED, firstAttempt.getState());
        assertEquals(DispatchState.ACCEPTED, retry.getState(),
                "retrying a proven pre-dispatch transport failure must be able to reach a successful dispatch");
        assertEquals(2, invoker.authorizeCallCount(),
                "authorize succeeded both times; only lookupClient's failure was retried");
        assertEquals(2, invoker.lookupClientCallCount(), "lookupClient ran on the original attempt and the retry");
        assertEquals(1, invoker.dispatchCallCount(),
                "dispatch ran exactly once: never on the failed attempt, exactly once on the retry");
    }

    @Test
    void dispatch_isCalledAtMostOncePerInvokeCall_defaultNoRetry() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        invoker.invoke(REF, PAYLOAD).block();
        assertEquals(1, invoker.dispatchCallCount());
    }

    @Test
    void invokeCalledAgainAfterASuccessfulDispatch_isANewIndependentAttempt_notAnInternalRetry() {
        // this invoker's own no-retry policy is about whether *its own code* calls dispatch
        // again within one invoke() call; it says nothing about, and is distinct from, whatever
        // retry a provider manages internally after accepting a request. Calling invoke() a
        // second time is always a brand-new attempt, fully re-authorized, never state this class
        // carries over from the first call.
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        invoker.invoke(REF, PAYLOAD).block();
        invoker.invoke(REF, PAYLOAD).block();
        assertEquals(2, invoker.authorizeCallCount(), "the second invoke() call is independently re-authorized");
        assertEquals(2, invoker.dispatchCallCount(), "each invoke() call may dispatch once; two calls, two dispatches");
    }

    @Test
    void providerManagedRetry_isInvisibleToAndDistinctFromThisInvokersOwnNoRetryPolicy() {
        // models a provider SDK that manages its own internal retry while servicing one real
        // call: those attempts happen entirely inside the single dispatch() call this invoker
        // made, invisible to and never counted against this invoker's own at-most-once policy.
        final AtomicInteger providerInternalAttempts = new AtomicInteger();
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(() -> {
            providerInternalAttempts.incrementAndGet();
            providerInternalAttempts.incrementAndGet();
            providerInternalAttempts.incrementAndGet();
            return Mono.just(DispatchOutcome.accepted("req-1"));
        });
        invoker.invoke(REF, PAYLOAD).block();
        assertEquals(1, invoker.dispatchCallCount(),
                "this invoker's own no-retry policy counts calls to dispatch(), not what a provider does inside one call");
        assertEquals(3, providerInternalAttempts.get(),
                "the provider's own internal retries happened entirely inside the single dispatch() call made");
    }

    @Test
    void dispatch_mayResolveToEveryNonNotDispatchedState_completedSuccess() {
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(
                () -> Mono.just(DispatchOutcome.completed(new byte[] {9}, "req-1")));
        final InvokeResult result = invoker.invoke(REF, PAYLOAD).block();
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertFalse(result.getFailure().isPresent());
    }

    @Test
    void dispatch_mayResolveToEveryNonNotDispatchedState_completedWithProviderReportedFailure() {
        final FunctionInvocationException failure = FunctionInvocationException.forFunction("invoke", REF, null);
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(
                () -> Mono.just(DispatchOutcome.completedWithFailure(failure, "req-1")));
        final InvokeResult result = invoker.invoke(REF, PAYLOAD).block();
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertSame(failure, result.getFailure().orElseThrow());
    }

    @Test
    void dispatch_mayResolveToEveryNonNotDispatchedState_outcomeUnknown() {
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(
                () -> Mono.just(DispatchOutcome.outcomeUnknown("req-1")));
        final InvokeResult result = invoker.invoke(REF, PAYLOAD).block();
        assertEquals(DispatchState.OUTCOME_UNKNOWN, result.getState());
    }

    @Test
    void dispatch_completingEmptyIsAContractViolation_errorsRatherThanSilentlyCompletingEmpty() {
        // FunctionInvoker#invoke's own contract: "never empty ... only erroring for a
        // programming-contract violation." A leaf's dispatch() completing without a value is
        // exactly such a violation, so this must surface as an error, not a silent empty Mono.
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(Mono::empty);
        assertThrows(AppbaseRuntimeException.class, () -> invoker.invoke(REF, PAYLOAD).block());
    }

    @Test
    void dispatch_rawErrorPropagatesAsInvokesOwnErrorSignalUnchanged_notSilentlyWrappedIntoAFakeResult() {
        // a leaf's dispatch() raising a raw Throwable (instead of reporting a normal provider/
        // transport failure through DispatchOutcome) is itself a programming-contract violation;
        // this must propagate as invoke()'s own error signal unchanged, never silently absorbed
        // into a fabricated InvokeResult.
        final RuntimeException leafBug = new IllegalStateException("leaf forgot to wrap this failure");
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.error(leafBug));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .expectErrorMatches(e -> e == leafBug)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void dispatch_receivesTheExactRefAndPayloadPassedToInvoke_idempotencyKeyPropagationPrerequisite() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        invoker.invoke(REF, PAYLOAD).block();
        assertSame(REF, invoker.lastDispatchRef());
        assertSame(PAYLOAD, invoker.lastDispatchPayload());
        assertEquals("idem-1", invoker.lastDispatchPayload().getIdempotencyKey().orElseThrow());
    }

    @Test
    void idempotencyKey_isTheSameValueOnEveryAttempt_targetDeduplicationPrerequisite() {
        // the prerequisite the merged Plan's target-side deduplication relies on: a leaf's own
        // dispatch() must see the identical idempotency-key *value* on every attempt that carries
        // the same Payload, so the provider (or the leaf itself) can use it as a dedup key.
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        invoker.invoke(REF, PAYLOAD).block();
        final String firstKey = invoker.lastDispatchPayload().getIdempotencyKey().orElseThrow();
        invoker.invoke(REF, PAYLOAD).block();
        final String secondKey = invoker.lastDispatchPayload().getIdempotencyKey().orElseThrow();
        assertEquals(firstKey, secondKey, "the same Payload must propagate the same idempotency key on every attempt");
    }

    @Test
    void idempotencyKey_whenTargetProvesDeduplication_repeatedKeyNeverCausesASecondRealEffect() {
        final DeduplicatingFunctionInvoker invoker = new DeduplicatingFunctionInvoker(true);
        final Payload payload = new Payload(new byte[] {1}, Collections.emptyMap(), "idem-dedup-1");
        final InvokeResult first = invoker.invoke(REF, payload).block();
        final InvokeResult second = invoker.invoke(REF, payload).block();
        assertEquals(first.getProviderRequestId(), second.getProviderRequestId());
        assertEquals(1, invoker.realEffectCount(),
                "a target that proves deduplication must never perform the real effect twice for the same key");
    }

    @Test
    void idempotencyKey_whenTargetCannotProveDeduplication_repeatedKeyFailsClosedRatherThanRiskingADuplicateEffect() {
        final DeduplicatingFunctionInvoker invoker = new DeduplicatingFunctionInvoker(false);
        final Payload payload = new Payload(new byte[] {1}, Collections.emptyMap(), "idem-nodedup-1");
        invoker.invoke(REF, payload).block();
        StepVerifier.create(invoker.invoke(REF, payload))
                .expectError(IllegalStateException.class)
                .verify(Duration.ofSeconds(5));
        assertEquals(1, invoker.realEffectCount(), "fail-closed must prevent ever reaching a second real effect");
    }

    @Test
    void cancellationAfterDispatchWasSubscribed_runsTheAuditHook_butDeliversNoSignal() {
        final AtomicBoolean audited = new AtomicBoolean(false);
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.withCancellationAudit(Mono::never, () -> audited.set(true));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .thenAwait(Duration.ofMillis(10))
                .thenCancel()
                .verify(Duration.ofSeconds(5));
        assertTrue(audited.get(), "cancellation after dispatch was subscribed must reach the audit hook");
        assertEquals(1, invoker.dispatchCallCount());
        assertEquals(1, invoker.possibleOutcomeUnknownFromCancellationCount(),
                "the mandatory record is independent of, and in addition to, the leaf's own audit hook");
    }

    @Test
    void cancellationAfterDispatchWasSubscribed_recordsMandatorily_evenWithTheDefaultNoOpAuditHook() {
        // a true Reactor cancellation (StepVerifier#thenCancel -- a real cancelled subscriber,
        // never delivered any terminal signal), not invokeWithTimeout()'s surviving-subscriber
        // timeout mapping, which is a different observable event entirely. The overridable audit
        // hook is left at its default no-op (succeedingThrough passes no cancellation callback):
        // this proves the reusable kit's own record happens regardless, because incrementing it
        // was never that hook's responsibility to begin with.
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(Mono::never);
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .thenAwait(Duration.ofMillis(10))
                .thenCancel()
                .verify(Duration.ofSeconds(5));
        assertEquals(1, invoker.possibleOutcomeUnknownFromCancellationCount(),
                "the reusable kit must record this ambiguity itself, regardless of any leaf's own audit hook");
    }

    @Test
    void cancellationBeforeDispatchWasEverSubscribed_neverRunsTheAuditHook_andNeverCallsDispatch() {
        final AtomicBoolean audited = new AtomicBoolean(false);
        final RecordingSequencedFunctionInvoker invoker = new RecordingSequencedFunctionInvoker(
                Mono::never,
                Mono::never,
                () -> Mono.just(DispatchOutcome.accepted("should-never-be-reached")),
                () -> audited.set(true));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .thenAwait(Duration.ofMillis(10))
                .thenCancel()
                .verify(Duration.ofSeconds(5));
        assertFalse(audited.get(), "nothing dispatch-side happened, so there is nothing ambiguous to audit");
        assertEquals(0, invoker.dispatchCallCount());
        assertEquals(0, invoker.possibleOutcomeUnknownFromCancellationCount(),
                "nothing dispatch-side happened, so the mandatory record must not increment either");
    }

    @Test
    void invokeWithTimeout_preDispatchTimeout_resolvesToNotDispatched_usingProductionDispatchPhaseState() {
        // the production reusable mechanism, exercised for real (not a test-only helper): a
        // pre-dispatch timeout must resolve the returned Mono<InvokeResult> to NOT_DISPATCHED,
        // not merely deliver a raw TimeoutException the caller has to interpret itself. The
        // mapping decision comes from AbstractSequencedFunctionInvoker's own internal
        // dispatch-phase state; dispatchCallCount() below is independent corroboration, not the
        // mechanism under test.
        final RecordingSequencedFunctionInvoker invoker = new RecordingSequencedFunctionInvoker(
                Mono::never, Mono::never, () -> Mono.just(DispatchOutcome.accepted("should-never-be-reached")), null);
        final InvokeResult result = invoker.invokeWithTimeout(REF, PAYLOAD, Duration.ofMillis(20))
                .block(Duration.ofSeconds(5));
        assertEquals(DispatchState.NOT_DISPATCHED, result.getState());
        assertEquals(0, invoker.dispatchCallCount(), "dispatch must never have started for this to be NOT_DISPATCHED");
    }

    @Test
    void invokeWithTimeout_postDispatchTimeout_resolvesToOutcomeUnknown_evenWithTheDefaultNoOpAuditHook() {
        // once dispatch was subscribed, the same production mechanism must resolve to
        // OUTCOME_UNKNOWN instead -- and it does so using only its own internal dispatch-phase
        // state, never this leaf's cancellation audit hook (here left at its default no-op, via
        // succeedingThrough's null hook): a leaf that never overrides
        // auditPossibleDispatchDuringCancellation still gets a correctly mapped InvokeResult.
        final RecordingSequencedFunctionInvoker invoker = RecordingSequencedFunctionInvoker.succeedingThrough(Mono::never);
        final InvokeResult result = invoker.invokeWithTimeout(REF, PAYLOAD, Duration.ofMillis(20))
                .block(Duration.ofSeconds(5));
        assertEquals(DispatchState.OUTCOME_UNKNOWN, result.getState());
        assertEquals(1, invoker.dispatchCallCount(), "dispatch must have started for this to be OUTCOME_UNKNOWN");
    }

    @Test
    void invoke_authorizeDoesNotRunBeforeSubscription_notEagerlyOnAssembly() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        final Mono<InvokeResult> assembled = invoker.invoke(REF, PAYLOAD);
        assertEquals(0, invoker.authorizeCallCount(), "authorize must not run before the returned Mono is subscribed");
        assembled.block();
        assertEquals(1, invoker.authorizeCallCount());
    }

    @Test
    void invoke_nullRef_failsClosed() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        assertThrows(AppbaseRuntimeException.class, () -> invoker.invoke(null, PAYLOAD));
    }

    @Test
    void invoke_nullPayload_failsClosed() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(DispatchOutcome.accepted("req-1")));
        assertThrows(AppbaseRuntimeException.class, () -> invoker.invoke(REF, null));
    }
}
