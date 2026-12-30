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

package com.viveworks.appbase.client.cloud.aws.lambda;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.util.Optional;

/**
 * What the injected {@link AwsLambdaClient} resolves to for one successful round trip --
 * "successful" meaning the provider responded at all, not that the function itself succeeded:
 * {@link #getFunctionError()} is how {@link LambdaFunctionInvoker#dispatch} tells a function's own
 * reported error (a {@link
 * com.viveworks.appbase.client.cloud.serverless.invoke.DispatchState#COMPLETED} outcome, not a
 * transport failure) apart from a true success. A provider-side rejection the request never
 * reached the function for (for example, throttling) is not modeled here at all -- see {@link
 * AwsLambdaThrottlingException}, a separate error signal {@link AwsLambdaClient#invoke} raises
 * instead of resolving to one of these.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AwsLambdaInvokeResponse {

    private final byte[] payload;
    private final String functionError;
    private final String requestId;

    public AwsLambdaInvokeResponse(final byte[] payload, final String functionError, final String requestId) {
        this.payload = payload == null ? new byte[0] : payload.clone();
        this.functionError = functionError;
        this.requestId = SafeIdentifiers.require(requestId, "requestId");
    }

    /**
     * Returns the response payload.
     *
     * @return a defensive copy of the response payload; empty for an asynchronous (Event)
     *         invocation, which never carries one
     */
    public byte[] getPayload() {
        return payload.clone();
    }

    /**
     * The function's own reported error classification (AWS reports this as a short, fixed-shape
     * string, e.g. {@code "Unhandled"} or {@code "Handled"} -- never the function's own raw error
     * message, which this type does not carry at all).
     *
     * @return the function error classification, if the function reported one
     */
    public Optional<String> getFunctionError() {
        return Optional.ofNullable(functionError);
    }

    public String getRequestId() {
        return requestId;
    }

    /** Never includes the payload: it may carry caller data this type cannot call safe to log. */
    @Override
    public String toString() {
        return "AwsLambdaInvokeResponse{" +
                "payloadLength=" + payload.length +
                ", hasFunctionError=" + (functionError != null) +
                ", requestId='" + requestId + "'" +
                '}';
    }
}
