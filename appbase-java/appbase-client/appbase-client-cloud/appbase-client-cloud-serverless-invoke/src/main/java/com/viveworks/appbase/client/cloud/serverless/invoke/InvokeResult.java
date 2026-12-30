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

import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * The terminal (or not-yet-terminal) outcome of one {@code invoke(FunctionRef, Payload)} call:
 * exactly one {@link DispatchState}, plus whichever of a response body, a provider request id, or
 * a {@link FunctionInvocationException} that state admits. Construction is only through the
 * per-state factory methods below, so an {@link InvokeResult} can never claim a response body for
 * a state other than {@link DispatchState#COMPLETED}, or a failure for {@link
 * DispatchState#ACCEPTED}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class InvokeResult {

    private final DispatchState state;
    private final byte[] response;
    private final String providerRequestId;
    private final FunctionInvocationException failure;

    private InvokeResult(final DispatchState state, final byte[] response, final String providerRequestId,
            final FunctionInvocationException failure)
    {
        this.state = state;
        this.response = response;
        this.providerRequestId = providerRequestId;
        this.failure = failure;
    }

    /**
     * No provider accepted the request; a pre-dispatch transport/validation failure caused it.
     *
     * @param failure the pre-dispatch failure
     * @return a new {@link InvokeResult} in state {@link DispatchState#NOT_DISPATCHED}
     */
    public static InvokeResult notDispatched(final FunctionInvocationException failure) {
        AppbaseUtil.notNull(failure, "failure");
        return new InvokeResult(DispatchState.NOT_DISPATCHED, null, null, failure);
    }

    /**
     * The provider acknowledged an asynchronous invocation; completion is not yet known.
     *
     * @param providerRequestId the provider's request id
     * @return a new {@link InvokeResult} in state {@link DispatchState#ACCEPTED}
     */
    public static InvokeResult accepted(final String providerRequestId) {
        AppbaseUtil.notNull(providerRequestId, "providerRequestId");
        return new InvokeResult(DispatchState.ACCEPTED, null, providerRequestId, null);
    }

    /**
     * A terminal success response is known.
     *
     * @param response the success response body
     * @param providerRequestId the provider's request id
     * @return a new {@link InvokeResult} in state {@link DispatchState#COMPLETED}
     */
    public static InvokeResult completed(final byte[] response, final String providerRequestId) {
        AppbaseUtil.notNull(response, "response");
        AppbaseUtil.notNull(providerRequestId, "providerRequestId");
        return new InvokeResult(DispatchState.COMPLETED, response.clone(), providerRequestId, null);
    }

    /**
     * A terminal provider-reported function/transport error is known.
     *
     * @param failure the provider-reported function/transport error
     * @param providerRequestId the provider's request id
     * @return a new {@link InvokeResult} in state {@link DispatchState#COMPLETED}
     */
    public static InvokeResult completedWithFailure(
            final FunctionInvocationException failure, final String providerRequestId)
    {
        AppbaseUtil.notNull(failure, "failure");
        AppbaseUtil.notNull(providerRequestId, "providerRequestId");
        return new InvokeResult(DispatchState.COMPLETED, null, providerRequestId, failure);
    }

    /**
     * Dispatch may have occurred, but the client cannot prove the remote outcome either way --
     * a post-dispatch timeout/cancellation with no real provider cancellation confirmation, or an
     * ambiguous transport failure after the request may already have reached the provider.
     *
     * @param providerRequestId the provider's request id, if the client ever observed one, else {@code null}
     * @return a new {@link InvokeResult} in state {@link DispatchState#OUTCOME_UNKNOWN}
     */
    public static InvokeResult outcomeUnknown(final String providerRequestId) {
        return new InvokeResult(DispatchState.OUTCOME_UNKNOWN, null, providerRequestId, null);
    }

    public DispatchState getState() {
        return state;
    }

    /**
     * Returns the success response body, if any.
     *
     * @return a defensive copy of the success response body, present only when {@link #getState()}
     *         is {@link DispatchState#COMPLETED} without a failure
     */
    public Optional<byte[]> getResponse() {
        return Optional.ofNullable(response).map(byte[]::clone);
    }

    public Optional<String> getProviderRequestId() {
        return Optional.ofNullable(providerRequestId);
    }

    public Optional<FunctionInvocationException> getFailure() {
        return Optional.ofNullable(failure);
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof InvokeResult)) {
            return false;
        }
        final InvokeResult that = (InvokeResult) o;
        return state == that.state &&
                Arrays.equals(response, that.response) &&
                Objects.equals(providerRequestId, that.providerRequestId) &&
                Objects.equals(failure, that.failure);
    }

    @Override
    public int hashCode() {
        return Objects.hash(state, Arrays.hashCode(response), providerRequestId, failure);
    }

    /**
     * Never echoes the raw provider request id: the neutral factories accept any non-null {@code
     * String} for it, so an unvalidated or hostile provider response could otherwise inject
     * arbitrary content (including control characters) into logs built from this.
     */
    @Override
    public String toString() {
        return "InvokeResult{" +
                "state=" + state +
                ", hasResponse=" + (response != null) +
                ", hasProviderRequestId=" + (providerRequestId != null) +
                ", failure=" + failure +
                '}';
    }
}
