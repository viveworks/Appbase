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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dogfoods {@link AbstractSequencedFunctionInvoker} against the {@link RecordingSequencedFunctionInvoker}
 * fake boundary, proving the N01 shared contract kit's structural guarantees that a real leaf
 * (N02-N04) will inherit unchanged by extending the same base class: authorization-before-lookup
 * ordering, every {@link DispatchState} transition {@link #dispatch} can honestly produce,
 * dispatch called at most once (default no-retry), the safety precondition for retrying a {@link
 * DispatchState#NOT_DISPATCHED} outcome (proven operationally, not just by call-count assertion),
 * idempotency-key propagation and the target-deduplication prerequisite it exists for,
 * cancellation handled through the audit hook rather than an impossible delivered signal, the
 * observable pre- versus post-dispatch timeout mapping a caller-applied {@code Mono.timeout}
 * produces, and this invoker's own no-retry policy as distinct from whatever retry a provider
 * manages internally after accepting a request.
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
    void provenPreDispatchTransportRetry_twoFullInvokeCallsAfterAuthFailure_dispatchStillNeverRan() {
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
    }

    @Test
    void observablePreDispatchTimeout_deliversATimeoutErrorDirectly_neverRunsDispatchOrTheAuditHook() {
        // a caller-applied Mono.timeout before dispatch was ever subscribed is observable to the
        // caller as onError(TimeoutException) -- unlike a true cancellation, it is not silent --
        // and nothing provider-side ever ran, so there is nothing for the audit hook to record.
        final AtomicBoolean audited = new AtomicBoolean(false);
        final RecordingSequencedFunctionInvoker invoker = new RecordingSequencedFunctionInvoker(
                Mono::never,
                Mono::never,
                () -> Mono.just(DispatchOutcome.accepted("should-never-be-reached")),
                () -> audited.set(true));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD).timeout(Duration.ofMillis(20)))
                .expectError(TimeoutException.class)
                .verify(Duration.ofSeconds(5));
        assertFalse(audited.get(), "a pre-dispatch timeout never reached dispatch, so nothing is ambiguous");
        assertEquals(0, invoker.dispatchCallCount());
    }

    @Test
    void observablePostDispatchTimeout_deliversATimeoutErrorToTheCaller_andStillRunsTheAuditHook() {
        // once dispatch was subscribed, a caller-applied Mono.timeout both delivers an observable
        // onError(TimeoutException) to the caller (the mapping this test names) and, because
        // Reactor's timeout operator cancels the upstream on timeout, also triggers the same
        // audit hook a true cancellation would -- the two mechanisms compose, they do not
        // conflict: the caller's own error signal, and this class's internal cancellation audit.
        final AtomicBoolean audited = new AtomicBoolean(false);
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.withCancellationAudit(Mono::never, () -> audited.set(true));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD).timeout(Duration.ofMillis(20)))
                .expectError(TimeoutException.class)
                .verify(Duration.ofSeconds(5));
        assertTrue(audited.get(), "the audit hook must still run: dispatch was subscribed before the timeout fired");
        assertEquals(1, invoker.dispatchCallCount());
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
