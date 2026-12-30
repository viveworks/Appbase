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

/**
 * The injected AWS client seam the scope this task ships names: {@link LambdaFunctionInvoker}
 * depends on this interface, never a concrete SDK type directly, so a fake implementation can
 * stand in for tests exactly as {@code RecordingSequencedFunctionInvoker} stands in for a leaf in
 * N01's own tests. {@code DefaultAwsLambdaClient}, a real implementation adapting {@code
 * software.amazon.awssdk.services.lambda.LambdaAsyncClient} (converting its {@code
 * CompletableFuture} return type to {@link Mono} via {@code Mono.fromFuture}), is a deliberately
 * deferred follow-up checkpoint -- see this module's README -- not a silent omission: nothing
 * here or in {@link LambdaFunctionInvoker} needs to change when it lands, since both already
 * depend only on this interface.
 *
 * <p>Must resolve to exactly one {@link AwsLambdaInvokeResponse}, or error with {@link
 * AwsLambdaThrottlingException} or {@link AwsLambdaRejectedException} only for a definitively
 * known provider rejection. A transport break or timeout cannot prove rejection and must not
 * use either typed exception. {@link LambdaFunctionInvoker#dispatch} maps unknown client errors
 * to an ambiguous outcome without retrying.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface AwsLambdaClient {

    /**
     * Invokes one function. Called at most once per {@link LambdaFunctionInvoker#dispatch} call;
     * this interface itself does not retry, matching the N01 kit's own no-leaf-owned-retry-stack
     * rule.
     *
     * @param request the function name, qualifier, invocation type, and payload to send
     * @return a {@link Mono} resolving to exactly one {@link AwsLambdaInvokeResponse}, or
     *         erroring with a typed known rejection or an unclassified client error
     */
    Mono<AwsLambdaInvokeResponse> invoke(AwsLambdaInvokeRequest request);
}
