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

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.serverless.invoke.AbstractSequencedFunctionInvoker;
import com.viveworks.appbase.client.cloud.serverless.invoke.DispatchOutcome;
import com.viveworks.appbase.client.cloud.serverless.invoke.FunctionInvocationException;
import com.viveworks.appbase.client.cloud.serverless.invoke.FunctionRef;
import com.viveworks.appbase.client.cloud.serverless.invoke.Payload;
import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Mono;

/**
 * The N02 AWS Lambda leaf: extends the N01 shared contract kit's {@code
 * AbstractSequencedFunctionInvoker} unchanged, adding only what is specific to Lambda --
 * qualifier/invocation-type configuration, the asynchronous invocation's stricter payload bound,
 * and mapping one {@link AwsLambdaInvokeResponse} or client failure to a {@link
 * DispatchOutcome}. Everything else -- stage ordering,
 * default no-retry, the timeout/cancellation mechanisms -- is inherited, not reimplemented.
 *
 * <p><b>One invoker, one function/qualifier target.</b> The function name, qualifier, and
 * invocation type are fixed at construction, not per {@link #invoke} call: a caller wanting a
 * different qualifier or invocation type constructs a different instance. This is a deliberate
 * scoping choice for this checkpoint -- see this module's README for why, and for what a later
 * checkpoint might change about it.
 *
 * <p>A function's own reported error, a typed provider rejection, and throttling are definitive
 * failures. Other client-publisher errors may follow delivery, so they become {@link
 * com.viveworks.appbase.client.cloud.serverless.invoke.DispatchState#OUTCOME_UNKNOWN} without a
 * second send. An empty client publisher remains a programming-contract error.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class LambdaFunctionInvoker extends AbstractSequencedFunctionInvoker {

    /**
     * Lambda's own asynchronous (Event) invocation payload limit, stricter than {@link
     * Payload#MAX_BODY_BYTES}'s neutral synchronous-only ceiling -- exactly the
     * "leaf's own real, mode/generation-specific limits... can be, and are expected to be,
     * stricter" case {@link Payload}'s own javadoc names.
     */
    static final int ASYNCHRONOUS_PAYLOAD_LIMIT_BYTES = 1024 * 1024;

    private final AwsLambdaClient client;
    private final LambdaInvocationType invocationType;
    private final LambdaQualifier qualifier;

    /**
     * Constructs a {@link LambdaFunctionInvoker} fixed to one function/qualifier/invocation-type
     * target.
     *
     * @param client the injected AWS Lambda client seam; see {@link AwsLambdaClient}'s own javadoc
     * @param invocationType {@link LambdaInvocationType#REQUEST_RESPONSE} or {@link
     *         LambdaInvocationType#EVENT}
     * @param qualifier the version/alias to invoke, or {@code null} for the unqualified (
     *         {@code $LATEST}) function
     */
    public LambdaFunctionInvoker(
            final AwsLambdaClient client, final LambdaInvocationType invocationType, final LambdaQualifier qualifier)
    {
        this.client = AppbaseUtil.notNull(client, "client");
        this.invocationType = AppbaseUtil.notNull(invocationType, "invocationType");
        this.qualifier = qualifier;
    }

    @Override
    protected Mono<FunctionInvocationException> authorize(final FunctionRef ref, final Payload payload) {
        if (ref.getProvider() != CloudProvider.AWS) {
            return Mono.just(FunctionInvocationException.forFunction("invoke", ref,
                    new IllegalArgumentException("LambdaFunctionInvoker only accepts CloudProvider.AWS")));
        }
        if (invocationType == LambdaInvocationType.EVENT && payload.getBody().length > ASYNCHRONOUS_PAYLOAD_LIMIT_BYTES) {
            return Mono.just(FunctionInvocationException.forFunction("invoke", ref, new IllegalArgumentException(
                    "payload of " + payload.getBody().length + " bytes exceeds Lambda's asynchronous " +
                            "(Event) invocation limit of " + ASYNCHRONOUS_PAYLOAD_LIMIT_BYTES + " bytes")));
        }
        return Mono.empty();
    }

    @Override
    protected Mono<FunctionInvocationException> lookupClient(final FunctionRef ref, final Payload payload) {
        // the injected client is resolved once, at construction (already validated non-null
        // there); this stage exists to keep the kit's three-stage shape explicit, not because
        // there is a further network-side client resolution for this leaf to perform here.
        return Mono.empty();
    }

    @Override
    protected Mono<DispatchOutcome> dispatch(final FunctionRef ref, final Payload payload) {
        final AwsLambdaInvokeRequest request =
                new AwsLambdaInvokeRequest(ref.getSelector(), qualifier, invocationType, payload.getBody());
        return client.invoke(request).materialize().map(signal -> {
            if (signal.isOnNext()) {
                return toDispatchOutcome(ref, signal.get());
            }
            if (signal.isOnError()) {
                return toErrorOutcome(ref, signal.getThrowable());
            }
            throw new IllegalStateException("AWS Lambda client completed without a response");
        });
    }

    private DispatchOutcome toErrorOutcome(final FunctionRef ref, final Throwable error) {
        if (error instanceof AwsLambdaThrottlingException) {
            final AwsLambdaThrottlingException throttling = (AwsLambdaThrottlingException) error;
            return DispatchOutcome.completedWithFailure(
                    FunctionInvocationException.forFunction("invoke", ref, throttling), throttling.getRequestId());
        }
        if (error instanceof AwsLambdaRejectedException) {
            final AwsLambdaRejectedException rejection = (AwsLambdaRejectedException) error;
            return DispatchOutcome.completedWithFailure(
                    FunctionInvocationException.forFunction("invoke", ref, rejection), rejection.getRequestId());
        }
        return DispatchOutcome.outcomeUnknown(null);
    }

    private DispatchOutcome toDispatchOutcome(final FunctionRef ref, final AwsLambdaInvokeResponse response) {
        if (invocationType == LambdaInvocationType.EVENT) {
            // asynchronous: the provider only acknowledges receipt; its own completion is not
            // known to this call, regardless of what the response otherwise reports.
            return DispatchOutcome.accepted(response.getRequestId());
        }
        if (response.getFunctionError().isPresent()) {
            return DispatchOutcome.completedWithFailure(
                    FunctionInvocationException.forFunction("invoke", ref,
                            new RuntimeException("Lambda function reported its own error")),
                    response.getRequestId());
        }
        return DispatchOutcome.completed(response.getPayload(), response.getRequestId());
    }
}
