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
 * ordering, dispatch called at most once (default no-retry), the safety precondition for
 * retrying a {@link DispatchState#NOT_DISPATCHED} outcome, idempotency-key propagation, and
 * cancellation handled through the audit hook rather than an impossible delivered signal.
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
    void dispatch_isCalledAtMostOncePerInvokeCall_defaultNoRetry() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(InvokeResult.accepted("req-1")));
        invoker.invoke(REF, PAYLOAD).block();
        assertEquals(1, invoker.dispatchCallCount());
    }

    @Test
    void dispatch_receivesTheExactRefAndPayloadPassedToInvoke_idempotencyKeyPropagationPrerequisite() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(InvokeResult.accepted("req-1")));
        invoker.invoke(REF, PAYLOAD).block();
        assertSame(REF, invoker.lastDispatchRef());
        assertSame(PAYLOAD, invoker.lastDispatchPayload());
        assertEquals("idem-1", invoker.lastDispatchPayload().getIdempotencyKey().orElseThrow());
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
                () -> Mono.just(InvokeResult.accepted("should-never-be-reached")),
                () -> audited.set(true));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .thenAwait(Duration.ofMillis(10))
                .thenCancel()
                .verify(Duration.ofSeconds(5));
        assertFalse(audited.get(), "nothing dispatch-side happened, so there is nothing ambiguous to audit");
        assertEquals(0, invoker.dispatchCallCount());
    }

    @Test
    void invoke_authorizeDoesNotRunBeforeSubscription_notEagerlyOnAssembly() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(InvokeResult.accepted("req-1")));
        final Mono<InvokeResult> assembled = invoker.invoke(REF, PAYLOAD);
        assertEquals(0, invoker.authorizeCallCount(), "authorize must not run before the returned Mono is subscribed");
        assembled.block();
        assertEquals(1, invoker.authorizeCallCount());
    }

    @Test
    void invoke_nullRef_failsClosed() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(InvokeResult.accepted("req-1")));
        assertThrows(AppbaseRuntimeException.class, () -> invoker.invoke(null, PAYLOAD));
    }

    @Test
    void invoke_nullPayload_failsClosed() {
        final RecordingSequencedFunctionInvoker invoker =
                RecordingSequencedFunctionInvoker.succeedingThrough(() -> Mono.just(InvokeResult.accepted("req-1")));
        assertThrows(AppbaseRuntimeException.class, () -> invoker.invoke(REF, null));
    }
}
