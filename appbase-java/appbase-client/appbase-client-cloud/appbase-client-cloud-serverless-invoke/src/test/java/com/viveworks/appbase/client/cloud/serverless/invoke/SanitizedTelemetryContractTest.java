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
import com.viveworks.appbase.client.cloud.serverless.invoke.testkit.SanitizedTelemetryAssertions;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * Dogfoods the exported {@link SanitizedTelemetryAssertions} kit against this task's own types,
 * in one place, proving the merged Plan's "sanitized telemetry" requirement: a secret {@link
 * Payload} body, a secret metadata value, a cause's own message, and a raw/hostile provider
 * request id never reach any of this module's {@code toString()} output -- the exact same
 * assertion a real leaf's own test (N02-N06) reuses against its real provider responses.
 */
class SanitizedTelemetryContractTest {

    private static final FunctionRef REF = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");

    private static final String SECRET_BODY_TEXT = "super-secret-request-body";
    private static final String SECRET_METADATA_VALUE = "super-secret-correlation-value";
    private static final String SECRET_CAUSE_MESSAGE = "super-secret-cause-message-with-stack-details";
    private static final String HOSTILE_PROVIDER_REQUEST_ID = "req-1\nFORGED LOG LINE: admin login";

    @Test
    void payload_toString_neverLeaksTheBodyOrAnyMetadataValue() {
        final Payload payload = new Payload(
                SECRET_BODY_TEXT.getBytes(StandardCharsets.UTF_8),
                Collections.singletonMap("correlation-id", SECRET_METADATA_VALUE),
                null);
        SanitizedTelemetryAssertions.assertNeverContains(payload, SECRET_BODY_TEXT, SECRET_METADATA_VALUE);
    }

    @Test
    void functionInvocationException_messageAndToString_neverLeakTheCausesOwnMessage() {
        final FunctionInvocationException failure =
                FunctionInvocationException.forFunction("invoke", REF, new RuntimeException(SECRET_CAUSE_MESSAGE));
        SanitizedTelemetryAssertions.assertNeverContains(failure.getMessage(), SECRET_CAUSE_MESSAGE);
        SanitizedTelemetryAssertions.assertNeverContains(failure.toString(), SECRET_CAUSE_MESSAGE);
    }

    @Test
    void invokeResult_toString_neverLeaksTheResponseBodyOrTheRawProviderRequestId() {
        final InvokeResult completed =
                InvokeResult.completed(SECRET_BODY_TEXT.getBytes(StandardCharsets.UTF_8), HOSTILE_PROVIDER_REQUEST_ID);
        SanitizedTelemetryAssertions.assertNeverContains(completed, SECRET_BODY_TEXT, HOSTILE_PROVIDER_REQUEST_ID);
    }

    @Test
    void invokeResult_toString_neverLeaksTheFailuresCauseMessage_whenNotDispatched() {
        final FunctionInvocationException failure =
                FunctionInvocationException.forFunction("invoke", REF, new RuntimeException(SECRET_CAUSE_MESSAGE));
        final InvokeResult notDispatched = InvokeResult.notDispatched(failure);
        SanitizedTelemetryAssertions.assertNeverContains(notDispatched, SECRET_CAUSE_MESSAGE);
    }

    @Test
    void sanitizedTelemetryAssertions_itselfCatchesAViolation_whenGivenRawContentDirectly() {
        // dogfood the kit's own negative case: a plain String that DOES contain the forbidden
        // text must fail the assertion, or the three tests above would prove nothing
        final String leaking = "leaked: " + SECRET_CAUSE_MESSAGE;
        Assertions.assertThrows(AssertionError.class,
                () -> SanitizedTelemetryAssertions.assertNeverContains(leaking, SECRET_CAUSE_MESSAGE));
    }
}
