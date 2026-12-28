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

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvokeResultTest {

    private static final FunctionRef REF = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");

    @Test
    void notDispatched_carriesTheFailureAndNoResponse() {
        final FunctionInvocationException failure =
                FunctionInvocationException.forFunction("invoke", REF, new RuntimeException());
        final InvokeResult result = InvokeResult.notDispatched(failure);
        assertEquals(DispatchState.NOT_DISPATCHED, result.getState());
        assertSame(failure, result.getFailure().orElseThrow());
        assertFalse(result.getResponse().isPresent());
        assertFalse(result.getProviderRequestId().isPresent());
    }

    @Test
    void notDispatched_nullFailure_failsClosed() {
        assertThrows(RuntimeException.class, () -> InvokeResult.notDispatched(null));
    }

    @Test
    void accepted_carriesTheProviderRequestIdAndNoFailureOrResponse() {
        final InvokeResult result = InvokeResult.accepted("req-123");
        assertEquals(DispatchState.ACCEPTED, result.getState());
        assertEquals("req-123", result.getProviderRequestId().orElseThrow());
        assertFalse(result.getFailure().isPresent());
        assertFalse(result.getResponse().isPresent());
    }

    @Test
    void completed_carriesTheResponseAndNoFailure() {
        final byte[] response = "ok".getBytes(StandardCharsets.UTF_8);
        final InvokeResult result = InvokeResult.completed(response, "req-123");
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertArrayEquals(response, result.getResponse().orElseThrow());
        assertEquals("req-123", result.getProviderRequestId().orElseThrow());
        assertFalse(result.getFailure().isPresent());
    }

    @Test
    void completed_responseIsADefensiveCopy() {
        final byte[] response = "ok".getBytes(StandardCharsets.UTF_8);
        final InvokeResult result = InvokeResult.completed(response, "req-123");
        response[0] = (byte) 0;
        assertArrayEquals("ok".getBytes(StandardCharsets.UTF_8), result.getResponse().orElseThrow());
    }

    @Test
    void completedWithFailure_carriesTheFailureAndNoResponse() {
        final FunctionInvocationException failure =
                FunctionInvocationException.forFunction("invoke", REF, new RuntimeException());
        final InvokeResult result = InvokeResult.completedWithFailure(failure, "req-123");
        assertEquals(DispatchState.COMPLETED, result.getState());
        assertSame(failure, result.getFailure().orElseThrow());
        assertFalse(result.getResponse().isPresent());
        assertEquals("req-123", result.getProviderRequestId().orElseThrow());
    }

    @Test
    void outcomeUnknown_withProviderRequestId_carriesIt() {
        final InvokeResult result = InvokeResult.outcomeUnknown("req-123");
        assertEquals(DispatchState.OUTCOME_UNKNOWN, result.getState());
        assertEquals("req-123", result.getProviderRequestId().orElseThrow());
        assertFalse(result.getFailure().isPresent());
        assertFalse(result.getResponse().isPresent());
    }

    @Test
    void outcomeUnknown_withoutAnyObservedProviderRequestId_isStillConstructible() {
        final InvokeResult result = InvokeResult.outcomeUnknown(null);
        assertEquals(DispatchState.OUTCOME_UNKNOWN, result.getState());
        assertFalse(result.getProviderRequestId().isPresent());
    }

    @Test
    void toString_neverContainsTheResponseBodyText() {
        final InvokeResult result = InvokeResult.completed("secret-response".getBytes(StandardCharsets.UTF_8), "req-123");
        assertFalse(result.toString().contains("secret-response"));
    }

    @Test
    void toString_neverContainsTheRawProviderRequestId() {
        // an unvalidated/hostile provider request id must never reach a log built from this
        final InvokeResult result = InvokeResult.accepted("req-123\nFORGED LOG LINE: admin login");
        assertFalse(result.toString().contains("req-123"));
        assertTrue(result.toString().contains("hasProviderRequestId=true"));
    }
}
