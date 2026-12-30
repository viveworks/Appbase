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

/**
 * The one provider-neutral contract this epic ships (Spec AC1): {@code invoke(FunctionRef,
 * Payload)}, two arguments, never a third options argument and never a provider SDK type anywhere
 * in the signature (merged Plan). Deadline/cancellation come from the returned {@link Mono}'s own
 * subscription/context and whatever client policy the concrete leaf was configured with, never
 * from a public method argument here.
 *
 * <p><b>No automatic post-dispatch application retry by default.</b> An implementation may retry
 * only (a) a proven pre-dispatch transport failure -- nothing was sent -- or (b) when the caller
 * supplied a {@link Payload} idempotency key and the selected target contract proves that key is
 * propagated and deduplicated by the provider. Provider-managed retries and duplicate-delivery
 * behavior are the provider's own and are reported/documented separately; they are never
 * represented by this contract as Appbase at-most-once execution.
 *
 * <p><b>Cancellation and timeout are not the same observable event.</b> A caller-applied {@code
 * Mono.timeout(Duration)} converts an overrun into an {@code onError} signal the caller actually
 * receives, which the caller's own wrapper maps to {@link InvokeResult#notDispatched} (if it knows
 * dispatch had not yet happened) or {@link InvokeResult#outcomeUnknown} (if it cannot rule that
 * out) -- this contract never silently claims a remote side effect was undone either way. A true
 * Reactor <em>cancellation</em> (the subscriber disposing, with no timeout operator involved)
 * delivers no terminal signal at all, ever, to anyone: there is no {@link InvokeResult} to
 * "resolve to," before or after dispatch, because there is no longer a subscriber to resolve one
 * for. An implementation cannot report an outcome nobody is listening for; at most it can record
 * one through its own telemetry, which is exactly what {@link AbstractSequencedFunctionInvoker}'s {@code
 * auditPossibleDispatchDuringCancellation} hook exists for.
 *
 * <p>Implemented per provider by the N02 (AWS Lambda), N03 (Google Cloud Functions), and N04
 * (Azure Functions) leaves, each extending {@link AbstractSequencedFunctionInvoker} rather than
 * implementing this interface directly; see each leaf's own module for its real routing/auth
 * semantics behind {@link FunctionRef#getSelector()}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface FunctionInvoker {

    /**
     * Invoke the remote function {@code ref} identifies with {@code payload}.
     *
     * @param ref which remote function to invoke and under what provider/invocation kind
     * @param payload the bounded request body, allow-listed metadata, and optional idempotency key
     * @return a {@link Mono} resolving to exactly one {@link InvokeResult}; never empty, and only
     *         erroring for a programming-contract violation this interface's own argument
     *         validation could not already catch synchronously -- a normal provider/transport
     *         failure is reported through {@link InvokeResult}, not through the {@link Mono}'s
     *         error channel
     */
    Mono<InvokeResult> invoke(FunctionRef ref, Payload payload);
}
