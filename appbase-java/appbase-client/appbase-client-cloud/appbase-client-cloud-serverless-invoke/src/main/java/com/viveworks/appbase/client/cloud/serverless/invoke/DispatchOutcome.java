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

/**
 * What {@link AbstractSequencedFunctionInvoker#dispatch} may return: exactly one of {@link
 * DispatchState#ACCEPTED}, {@link DispatchState#COMPLETED}, or {@link
 * DispatchState#OUTCOME_UNKNOWN} -- the three states a leaf can honestly report once the provider
 * call has run. There is deliberately no {@code notDispatched} factory here: unlike {@link
 * InvokeResult}, which a leaf never constructs directly, this type's public surface makes {@link
 * DispatchState#NOT_DISPATCHED} unreachable from a {@code dispatch} implementation by
 * construction, not merely by convention or javadoc -- the compiler itself rejects any attempt
 * by a leaf to claim a post-dispatch path never dispatched.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class DispatchOutcome {

    private final InvokeResult invokeResult;

    private DispatchOutcome(final InvokeResult invokeResult) {
        this.invokeResult = invokeResult;
    }

    /**
     * The provider acknowledged an asynchronous invocation; completion is not yet known.
     *
     * @param providerRequestId the provider's request id
     * @return a new {@link DispatchOutcome} in state {@link DispatchState#ACCEPTED}
     */
    public static DispatchOutcome accepted(final String providerRequestId) {
        return new DispatchOutcome(InvokeResult.accepted(providerRequestId));
    }

    /**
     * A terminal success response is known.
     *
     * @param response the success response body
     * @param providerRequestId the provider's request id
     * @return a new {@link DispatchOutcome} in state {@link DispatchState#COMPLETED}
     */
    public static DispatchOutcome completed(final byte[] response, final String providerRequestId) {
        return new DispatchOutcome(InvokeResult.completed(response, providerRequestId));
    }

    /**
     * A terminal provider-reported function/transport error is known.
     *
     * @param failure the provider-reported function/transport error
     * @param providerRequestId the provider's request id
     * @return a new {@link DispatchOutcome} in state {@link DispatchState#COMPLETED}
     */
    public static DispatchOutcome completedWithFailure(
            final FunctionInvocationException failure, final String providerRequestId)
    {
        return new DispatchOutcome(InvokeResult.completedWithFailure(failure, providerRequestId));
    }

    /**
     * Dispatch ran, but the client cannot prove the remote outcome either way -- a post-dispatch
     * timeout/cancellation with no real provider cancellation confirmation, or an ambiguous
     * transport failure after the request may already have reached the provider.
     *
     * @param providerRequestId the provider's request id, if the client ever observed one, else {@code null}
     * @return a new {@link DispatchOutcome} in state {@link DispatchState#OUTCOME_UNKNOWN}
     */
    public static DispatchOutcome outcomeUnknown(final String providerRequestId) {
        return new DispatchOutcome(InvokeResult.outcomeUnknown(providerRequestId));
    }

    /**
     * Package-visible by design: only {@link AbstractSequencedFunctionInvoker} itself converts a
     * {@link DispatchOutcome} into the public {@link InvokeResult} the caller receives.
     *
     * @return the equivalent {@link InvokeResult}
     */
    InvokeResult toInvokeResult() {
        return invokeResult;
    }
}
