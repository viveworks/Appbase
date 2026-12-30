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

import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * The fake {@link AwsLambdaClient} {@link LambdaFunctionInvokerTest} uses to prove {@link
 * LambdaFunctionInvoker}'s own dispatch-mapping logic without a real AWS call, the same role
 * {@code RecordingSequencedFunctionInvoker} plays for N01's own tests. Not exported: a real leaf
 * caller depends on {@code DefaultAwsLambdaClient} (a deferred follow-up, see the README), never
 * this fake.
 */
final class FakeAwsLambdaClient implements AwsLambdaClient {

    private final Function<AwsLambdaInvokeRequest, Mono<AwsLambdaInvokeResponse>> script;
    private final AtomicInteger invokeCalls = new AtomicInteger();
    private volatile AwsLambdaInvokeRequest lastRequest;

    FakeAwsLambdaClient(final Function<AwsLambdaInvokeRequest, Mono<AwsLambdaInvokeResponse>> script) {
        this.script = script;
    }

    static FakeAwsLambdaClient resolvingTo(final AwsLambdaInvokeResponse response) {
        return new FakeAwsLambdaClient(request -> Mono.just(response));
    }

    static FakeAwsLambdaClient throttling(final String requestId) {
        return new FakeAwsLambdaClient(request -> Mono.error(new AwsLambdaThrottlingException(requestId)));
    }

    static FakeAwsLambdaClient throttling(final String requestId, final int retryAfterSeconds) {
        return new FakeAwsLambdaClient(request ->
                Mono.error(new AwsLambdaThrottlingException(requestId, retryAfterSeconds)));
    }

    @Override
    public Mono<AwsLambdaInvokeResponse> invoke(final AwsLambdaInvokeRequest request) {
        invokeCalls.incrementAndGet();
        lastRequest = request;
        return script.apply(request);
    }

    int invokeCallCount() {
        return invokeCalls.get();
    }

    AwsLambdaInvokeRequest lastRequest() {
        return lastRequest;
    }
}
