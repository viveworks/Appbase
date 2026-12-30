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
import com.viveworks.appbase.client.cloud.serverless.invoke.DispatchState;
import com.viveworks.appbase.client.cloud.serverless.invoke.FunctionRef;
import com.viveworks.appbase.client.cloud.serverless.invoke.InvocationKind;
import com.viveworks.appbase.client.cloud.serverless.invoke.InvokeResult;
import com.viveworks.appbase.client.cloud.serverless.invoke.Payload;
import com.viveworks.appbase.client.cloud.serverless.invoke.testkit.SanitizedTelemetryAssertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proves {@link LambdaFunctionInvoker}'s own dispatch-mapping logic against {@link
 * FakeAwsLambdaClient}: invocation-mode mapping, qualifier routing, payload bounds, function
 * versus proven provider rejection and ambiguous transport break, throttling retry-after,
 * ambiguity/cancellation inherited unchanged from the N01 kit, and secret redaction. Not a
 * substitute for N01's own {@code SequencedFunctionInvokerTest}
 * -- stage ordering, default no-retry, and the timeout/cancellation mechanisms are that suite's
 * proof, inherited here unchanged by extending {@code AbstractSequencedFunctionInvoker}.
 */
class LambdaFunctionInvokerTest {

    private static final FunctionRef REF = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");

    private static Payload payloadOfSize(final int bytes) {
        return new Payload(new byte[bytes], Collections.emptyMap(), null);
    }

    @Test
    void requestResponse_success_resolvesToCompleted_withTheFunctionsOwnResponsePayload() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[] {9, 9}, null, "req-1"));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertFalse(result.getFailure().isPresent());
        assertEquals("req-1", result.getProviderRequestId().orElseThrow());
    }

    @Test
    void event_success_resolvesToAccepted_neverCompleted_regardlessOfResponseContent() {
        // asynchronous: the provider only acknowledges receipt; this call never learns the
        // function's own outcome, even if the fake response happened to carry a payload.
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[] {1}, null, "req-2"));
        final LambdaFunctionInvoker invoker = new LambdaFunctionInvoker(client, LambdaInvocationType.EVENT, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(DispatchState.ACCEPTED, result.getState());
        assertEquals("req-2", result.getProviderRequestId().orElseThrow());
    }

    @Test
    void functionOwnError_resolvesToCompletedWithFailure_notATransportFailure() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(null, "Unhandled", "req-3"));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertTrue(result.getFailure().isPresent(), "a function's own reported error is still a completed dispatch");
        assertEquals("req-3", result.getProviderRequestId().orElseThrow());
    }

    @Test
    void throttling_resolvesToCompletedWithFailure_carryingRequestIdAndRetryAfterHint() {
        // a known, definitive provider rejection -- never OUTCOME_UNKNOWN, which is reserved for
        // a genuinely ambiguous outcome.
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.throttling("req-4", 7);
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertTrue(result.getFailure().isPresent());
        assertEquals("req-4", result.getProviderRequestId().orElseThrow());
        final AwsLambdaThrottlingException cause = assertInstanceOf(AwsLambdaThrottlingException.class,
                result.getFailure().orElseThrow().getCause());
        assertEquals(7, cause.getRetryAfterSeconds().orElseThrow());
        assertEquals(1, client.invokeCallCount(), "LambdaFunctionInvoker itself never retries a throttling rejection");
    }

    @Test
    void provenNonThrottlingRejection_isCompletedWithFailure_withoutResend() {
        final FakeAwsLambdaClient client = new FakeAwsLambdaClient(request ->
                Mono.error(new AwsLambdaRejectedException("req-rejected")));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertEquals("req-rejected", result.getProviderRequestId().orElseThrow());
        assertInstanceOf(AwsLambdaRejectedException.class, result.getFailure().orElseThrow().getCause());
        assertEquals(1, client.invokeCallCount());
    }

    @Test
    void postDispatchTransportBreak_isOutcomeUnknown_withoutRawErrorOrResend() {
        final FakeAwsLambdaClient client = new FakeAwsLambdaClient(request ->
                Mono.error(new java.io.IOException("secret transport detail")));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(DispatchState.OUTCOME_UNKNOWN, result.getState());
        assertFalse(result.getFailure().isPresent());
        assertFalse(result.getProviderRequestId().isPresent());
        assertEquals(1, client.invokeCallCount());
    }

    @Test
    void emptyClientPublisher_isAProgrammingContractError() {
        final FakeAwsLambdaClient client = new FakeAwsLambdaClient(request -> Mono.empty());
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        StepVerifier.create(invoker.invoke(REF, payloadOfSize(3)))
                .expectError(IllegalStateException.class)
                .verify();
        assertEquals(1, client.invokeCallCount());
    }

    @Test
    void qualifier_isPropagatedUnchangedIntoTheRequestSentToTheClient() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "req-5"));
        final LambdaQualifier qualifier = LambdaQualifier.alias("PROD");
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, qualifier);
        invoker.invoke(REF, payloadOfSize(3)).block();
        assertEquals(qualifier, client.lastRequest().getQualifier().orElseThrow());
        assertEquals("my-function", client.lastRequest().getFunctionName());
    }

    @Test
    void unqualified_omitsTheQualifierFromTheRequest() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "req-6"));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        invoker.invoke(REF, payloadOfSize(3)).block();
        assertFalse(client.lastRequest().getQualifier().isPresent());
    }

    @Test
    void requestResponse_payloadWithinTheNeutralSynchronousCeiling_isDispatched() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "req-7"));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        // Payload's own constructor already enforces its neutral MAX_BODY_BYTES ceiling for
        // RequestResponse; a payload this large is accepted by this leaf.
        invoker.invoke(REF, payloadOfSize(Payload.MAX_BODY_BYTES)).block();
        assertEquals(1, client.invokeCallCount());
    }

    @Test
    void event_payloadOverItsStricterAsynchronousLimit_isNotDispatched_nothingSentToTheClient() {
        // Payload's own neutral ceiling (6 MiB) is far looser than Lambda's real 1 MiB
        // asynchronous limit; this leaf's own authorize() must catch the gap before any call.
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "should-never-be-reached"));
        final LambdaFunctionInvoker invoker = new LambdaFunctionInvoker(client, LambdaInvocationType.EVENT, null);
        final InvokeResult result =
                invoker.invoke(REF, payloadOfSize(LambdaFunctionInvoker.ASYNCHRONOUS_PAYLOAD_LIMIT_BYTES + 1)).block();
        assertEquals(DispatchState.NOT_DISPATCHED, result.getState());
        assertEquals(0, client.invokeCallCount(), "an oversized Event payload must never reach the provider");
    }

    @Test
    void event_payloadAtExactlyItsStricterAsynchronousLimit_isDispatched() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "req-8"));
        final LambdaFunctionInvoker invoker = new LambdaFunctionInvoker(client, LambdaInvocationType.EVENT, null);
        invoker.invoke(REF, payloadOfSize(LambdaFunctionInvoker.ASYNCHRONOUS_PAYLOAD_LIMIT_BYTES)).block();
        assertEquals(1, client.invokeCallCount());
    }

    @Test
    void event_payloadAboveTheOld256KiBLimit_butBelowOneMiB_isDispatched() {
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "req-event-current-limit"));
        final LambdaFunctionInvoker invoker = new LambdaFunctionInvoker(client, LambdaInvocationType.EVENT, null);
        final InvokeResult result = invoker.invoke(REF, payloadOfSize(256 * 1024 + 1)).block();
        assertEquals(DispatchState.ACCEPTED, result.getState());
        assertEquals(1, client.invokeCallCount());
    }

    @Test
    void nonAwsFunctionRef_isNotDispatched_nothingSentToTheClient() {
        final FunctionRef gcpRef = new FunctionRef(CloudProvider.GCP, InvocationKind.HTTP_TRIGGERED, "my-function");
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(new byte[0], null, "should-never-be-reached"));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(gcpRef, payloadOfSize(3)).block();
        assertEquals(DispatchState.NOT_DISPATCHED, result.getState());
        assertEquals(0, client.invokeCallCount());
    }

    @Test
    void postDispatchTimeout_resolvesToOutcomeUnknown_inheritedUnchangedFromTheN01Kit() {
        // ambiguity handling is not reimplemented by this leaf: invokeWithTimeout() is inherited
        // directly from AbstractSequencedFunctionInvoker.
        final FakeAwsLambdaClient client = new FakeAwsLambdaClient(request -> Mono.never());
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result =
                invoker.invokeWithTimeout(REF, payloadOfSize(3), Duration.ofMillis(20)).block(Duration.ofSeconds(5));
        assertEquals(DispatchState.OUTCOME_UNKNOWN, result.getState());
    }

    @Test
    void trueCancellationAfterDispatch_isMandatorilyRecorded_inheritedUnchangedFromTheN01Kit() {
        final FakeAwsLambdaClient client = new FakeAwsLambdaClient(request -> Mono.never());
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        StepVerifier.create(invoker.invoke(REF, payloadOfSize(3)))
                .thenAwait(Duration.ofMillis(10))
                .thenCancel()
                .verify(Duration.ofSeconds(5));
        assertEquals(1, invoker.possibleOutcomeUnknownFromCancellationCount());
    }

    @Test
    void secretRedaction_requestResponseAndFailureTelemetry_neverEchoTheRawPayloadOrFunctionError() {
        final byte[] secretPayload = "super-secret-body".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        final String secretFunctionError = "classified-internal-detail";
        final FakeAwsLambdaClient client = FakeAwsLambdaClient.resolvingTo(
                new AwsLambdaInvokeResponse(secretPayload, secretFunctionError, "req-9"));
        final LambdaFunctionInvoker invoker =
                new LambdaFunctionInvoker(client, LambdaInvocationType.REQUEST_RESPONSE, null);
        final InvokeResult result = invoker.invoke(REF, new Payload(secretPayload, Collections.emptyMap(), null)).block();

        SanitizedTelemetryAssertions.assertNeverContains(result, "super-secret-body", secretFunctionError);
        SanitizedTelemetryAssertions.assertNeverContains(client.lastRequest(), "super-secret-body");
        result.getFailure().ifPresent(failure ->
                SanitizedTelemetryAssertions.assertNeverContains(failure, "super-secret-body", secretFunctionError));
    }
}
