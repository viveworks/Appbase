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

/**
 * A definitive Lambda Invoke API rejection observed by the client. An adapter must construct
 * this only after receiving a provider rejection response with a request id, never for a timeout
 * or broken connection whose delivery status is unknown.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AwsLambdaRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String requestId;

    public AwsLambdaRejectedException(final String requestId) {
        super("AWS Lambda rejected this invoke attempt");
        this.requestId = SafeIdentifiers.require(requestId, "requestId");
    }

    public String getRequestId() {
        return requestId;
    }
}
