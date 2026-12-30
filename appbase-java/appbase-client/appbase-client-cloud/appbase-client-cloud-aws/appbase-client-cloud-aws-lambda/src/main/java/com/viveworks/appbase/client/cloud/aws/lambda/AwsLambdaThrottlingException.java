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

import java.util.OptionalInt;

/**
 * The provider explicitly rejected one invoke attempt for being over its concurrency/rate limit
 * (the real SDK's {@code TooManyRequestsException}). This is a definitively known provider
 * response, carrying its own request id, not an ambiguous transport failure -- {@link
 * LambdaFunctionInvoker#dispatch} maps it to {@link
 * com.viveworks.appbase.client.cloud.serverless.invoke.DispatchState#COMPLETED} with this
 * exception as the failure, never to {@code OUTCOME_UNKNOWN}. {@link AwsLambdaRetryClassifier}
 * is how a caller learns this specific failure is worth retrying (with backoff) -- this class
 * raises the signal, it never retries itself: retrying is the N01 kit's own no-leaf-owned-retry-
 * stack rule applied to throttling specifically, the same as every other failure shape.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AwsLambdaThrottlingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String requestId;
    private final Integer retryAfterSeconds;

    public AwsLambdaThrottlingException(final String requestId) {
        this(requestId, null);
    }

    public AwsLambdaThrottlingException(final String requestId, final Integer retryAfterSeconds) {
        super("AWS Lambda rejected this invoke attempt: over its concurrency/rate limit");
        this.requestId = SafeIdentifiers.require(requestId, "requestId");
        if (retryAfterSeconds != null && retryAfterSeconds < 0) {
            throw new IllegalArgumentException("retryAfterSeconds must be nonnegative");
        }
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public String getRequestId() {
        return requestId;
    }

    public OptionalInt getRetryAfterSeconds() {
        return retryAfterSeconds == null ? OptionalInt.empty() : OptionalInt.of(retryAfterSeconds);
    }
}
