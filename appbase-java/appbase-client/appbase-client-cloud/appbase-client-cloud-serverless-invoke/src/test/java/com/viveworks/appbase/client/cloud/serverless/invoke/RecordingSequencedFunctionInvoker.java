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

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * The "fake boundary" {@link AbstractSequencedFunctionInvoker} fixture {@link
 * SequencedFunctionInvokerTest} uses to prove the shared base class's own structural guarantees --
 * stage order, call counts, cancellation auditing, and payload propagation -- without needing a
 * real leaf (N02-N04) to exist yet. Not exported: a real leaf writes its own {@code authorize}/
 * {@code lookupClient}/{@code dispatch}, it does not reuse this scripted fake.
 */
final class RecordingSequencedFunctionInvoker extends AbstractSequencedFunctionInvoker {

    private final Supplier<Mono<FunctionInvocationException>> authorizeScript;
    private final Supplier<Mono<FunctionInvocationException>> lookupClientScript;
    private final Supplier<Mono<DispatchOutcome>> dispatchScript;
    private final Runnable cancellationAuditHook;

    private final AtomicInteger authorizeCalls = new AtomicInteger();
    private final AtomicInteger lookupClientCalls = new AtomicInteger();
    private final AtomicInteger dispatchCalls = new AtomicInteger();

    private volatile FunctionRef lastDispatchRef;
    private volatile Payload lastDispatchPayload;

    RecordingSequencedFunctionInvoker(
            final Supplier<Mono<FunctionInvocationException>> authorizeScript,
            final Supplier<Mono<FunctionInvocationException>> lookupClientScript,
            final Supplier<Mono<DispatchOutcome>> dispatchScript,
            final Runnable cancellationAuditHook)
    {
        this.authorizeScript = authorizeScript;
        this.lookupClientScript = lookupClientScript;
        this.dispatchScript = dispatchScript;
        this.cancellationAuditHook = cancellationAuditHook;
    }

    static RecordingSequencedFunctionInvoker succeedingThrough(final Supplier<Mono<DispatchOutcome>> dispatchScript) {
        return new RecordingSequencedFunctionInvoker(Mono::empty, Mono::empty, dispatchScript, null);
    }

    static RecordingSequencedFunctionInvoker failingAuthorization(final FunctionInvocationException failure) {
        // lookupClient/dispatch scripts are never expected to run; if they incorrectly did, each
        // would itself emit a value, and the test asserts the resulting *call counts* are zero --
        // a direct, counter-based check rather than relying on how a thrown Error would propagate
        // through the reactive chain.
        return new RecordingSequencedFunctionInvoker(
                () -> Mono.just(failure),
                Mono::empty,
                () -> Mono.just(DispatchOutcome.accepted("should-never-be-reached")),
                null);
    }

    static RecordingSequencedFunctionInvoker failingClientLookup(final FunctionInvocationException failure) {
        return new RecordingSequencedFunctionInvoker(
                Mono::empty,
                () -> Mono.just(failure),
                () -> Mono.just(DispatchOutcome.accepted("should-never-be-reached")),
                null);
    }

    static RecordingSequencedFunctionInvoker withCancellationAudit(
            final Supplier<Mono<DispatchOutcome>> dispatchScript, final Runnable cancellationAuditHook)
    {
        return new RecordingSequencedFunctionInvoker(Mono::empty, Mono::empty, dispatchScript, cancellationAuditHook);
    }

    /** Every stage succeeds, recording its own name into {@code order} (in call order) before doing so. */
    static RecordingSequencedFunctionInvoker recordingStageOrder(final List<String> order, final String providerRequestId) {
        return new RecordingSequencedFunctionInvoker(
                () -> {
                    order.add("authorize");
                    return Mono.empty();
                },
                () -> {
                    order.add("lookupClient");
                    return Mono.empty();
                },
                () -> {
                    order.add("dispatch");
                    return Mono.just(DispatchOutcome.accepted(providerRequestId));
                },
                null);
    }

    @Override
    protected Mono<FunctionInvocationException> authorize(final FunctionRef ref, final Payload payload) {
        authorizeCalls.incrementAndGet();
        return authorizeScript.get();
    }

    @Override
    protected Mono<FunctionInvocationException> lookupClient(final FunctionRef ref, final Payload payload) {
        lookupClientCalls.incrementAndGet();
        return lookupClientScript.get();
    }

    @Override
    protected Mono<DispatchOutcome> dispatch(final FunctionRef ref, final Payload payload) {
        dispatchCalls.incrementAndGet();
        lastDispatchRef = ref;
        lastDispatchPayload = payload;
        return dispatchScript.get();
    }

    @Override
    protected void auditPossibleDispatchDuringCancellation(final FunctionRef ref, final Payload payload) {
        if (cancellationAuditHook != null) {
            cancellationAuditHook.run();
        }
    }

    int authorizeCallCount() {
        return authorizeCalls.get();
    }

    int lookupClientCallCount() {
        return lookupClientCalls.get();
    }

    int dispatchCallCount() {
        return dispatchCalls.get();
    }

    FunctionRef lastDispatchRef() {
        return lastDispatchRef;
    }

    Payload lastDispatchPayload() {
        return lastDispatchPayload;
    }
}
