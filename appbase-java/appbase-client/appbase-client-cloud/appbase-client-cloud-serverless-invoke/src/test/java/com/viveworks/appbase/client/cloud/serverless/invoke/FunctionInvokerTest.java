/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/navaneeth-mysore/Appbase).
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
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Proves the {@link FunctionInvoker} contract shape itself -- the two-argument signature, one
 * {@link InvokeResult} per call, no SDK type anywhere -- against a fake implementation. A real
 * leaf's own provider semantics (N02-N04) and the shared cross-provider conformance kit are out
 * of this task's scope; this test only exercises the interface this task ships.
 */
class FunctionInvokerTest {

    private static final FunctionRef REF = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
    private static final Payload PAYLOAD = new Payload(new byte[] {1, 2, 3}, Collections.emptyMap(), null);

    @Test
    void invoke_fakeImplementation_resolvesToExactlyOneResult() {
        final FunctionInvoker invoker = (ref, payload) -> Mono.just(InvokeResult.accepted("req-1"));
        StepVerifier.create(invoker.invoke(REF, PAYLOAD))
                .assertNext(result -> assertEquals(DispatchState.ACCEPTED, result.getState()))
                .verifyComplete();
    }

    @Test
    void invoke_isCalledExactlyOncePerSubscription_notEagerlyOnAssembly() {
        final AtomicInteger calls = new AtomicInteger();
        final FunctionInvoker invoker = (ref, payload) -> Mono.fromCallable(() -> {
            calls.incrementAndGet();
            return InvokeResult.accepted("req-1");
        });
        final Mono<InvokeResult> assembled = invoker.invoke(REF, PAYLOAD);
        assertEquals(0, calls.get(), "a Mono-returning contract must not run eagerly before subscription");
        assembled.block();
        assertEquals(1, calls.get());
    }
}
