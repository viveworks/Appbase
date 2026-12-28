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
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.Optional;

/**
 * What {@link LambdaFunctionInvoker#dispatch} sends to the injected {@link AwsLambdaClient}: the
 * neutral {@link com.viveworks.appbase.client.cloud.serverless.invoke.Payload} body, already
 * validated and bounded by {@link LambdaFunctionInvoker#authorize}, paired with this leaf's own
 * function name/qualifier/invocation-type routing. Never carries a credential: those are the
 * injected client's own concern, resolved before this type exists.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AwsLambdaInvokeRequest {

    private final String functionName;
    private final LambdaQualifier qualifier;
    private final LambdaInvocationType invocationType;
    private final byte[] payload;

    public AwsLambdaInvokeRequest(
            final String functionName,
            final LambdaQualifier qualifier,
            final LambdaInvocationType invocationType,
            final byte[] payload)
    {
        this.functionName = SafeIdentifiers.require(functionName, "functionName");
        this.qualifier = qualifier;
        this.invocationType = AppbaseUtil.notNull(invocationType, "invocationType");
        this.payload = AppbaseUtil.notNull(payload, "payload").clone();
    }

    public String getFunctionName() {
        return functionName;
    }

    public Optional<LambdaQualifier> getQualifier() {
        return Optional.ofNullable(qualifier);
    }

    public LambdaInvocationType getInvocationType() {
        return invocationType;
    }

    /**
     * Returns the request payload.
     *
     * @return a defensive copy of the request payload
     */
    public byte[] getPayload() {
        return payload.clone();
    }

    /** Never includes the payload: it may carry caller data this type cannot call safe to log. */
    @Override
    public String toString() {
        return "AwsLambdaInvokeRequest{" +
                "functionName='" + functionName + "'" +
                ", qualifier=" + qualifier +
                ", invocationType=" + invocationType +
                ", payloadLength=" + payload.length +
                '}';
    }
}
