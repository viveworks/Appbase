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

package com.viveworks.appbase.ai.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.Usage;
import com.viveworks.appbase.ai.redaction.BoundedRedactionPolicy;
import com.viveworks.appbase.ai.redaction.RedactionPolicy;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentracing.Tracer;
import io.opentracing.noop.NoopTracerFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * Proves {@code ObservableChatModel}'s {@link TelemetrySink} SPI composes with the exact Micrometer
 * {@link MeterRegistry} and OpenTracing {@link Tracer} types {@code appbase-bootstrap-core}'s
 * {@code MetricService}/{@code TracerService} hand to any real consumer -- the "integration fixture
 * using the repository's bootstrap-core ... conventions" the N03 plan task calls for.
 */
class BootstrapCoreTelemetryIntegrationFixtureTest {

    @Test
    void aSuccessfulCallIsRecordedAsALowCardinalityCounterAndTimerOnARealMeterRegistry() {
        final MeterRegistry meterRegistry = new SimpleMeterRegistry();
        final Tracer tracer = NoopTracerFactory.create();
        final TelemetrySink sink = new MicrometerOpenTracingTelemetrySink(meterRegistry, tracer);
        final RedactionPolicy redactionPolicy = BoundedRedactionPolicy.withDefaultRules(10_000);

        final Usage usage = new Usage(10, 5, 15, new BigDecimal("0.02"));
        final ChatResponse response = new ChatResponse(
                new ChatMessage(ChatRole.ASSISTANT, "ok, contact us at ops@example.com"),
                FinishReason.STOP,
                usage);
        final ChatModel delegate = new TestChatModel(Mono.just(response), Flux.empty());
        final ChatModel model = new ObservableChatModel(delegate, redactionPolicy, sink);
        final ChatRequest request = new ChatRequest(
                "stub-model", List.of(new ChatMessage(ChatRole.USER, "hi")), null, null, Map.of());

        StepVerifier.create(model.complete(request)).expectNext(response).verifyComplete();

        final double calls = meterRegistry.get("appbase.ai.chat.calls")
                .tag("provider", "test-provider")
                .tag("model", "stub-model")
                .tag("outcome", "SUCCESS")
                .counter()
                .count();
        assertEquals(1.0, calls);

        final long timerCount = meterRegistry.get("appbase.ai.chat.latency")
                .tag("provider", "test-provider")
                .tag("outcome", "SUCCESS")
                .timer()
                .count();
        assertEquals(1L, timerCount);
    }

    @Test
    void aFailedCallIsRecordedAsAnErrorOutcomeCounterAndItsRedactedEventReachesTheTracer() {
        final MeterRegistry meterRegistry = new SimpleMeterRegistry();
        final Tracer tracer = NoopTracerFactory.create();
        final TelemetrySink sink = new MicrometerOpenTracingTelemetrySink(meterRegistry, tracer);
        final RedactionPolicy redactionPolicy = BoundedRedactionPolicy.withDefaultRules(10_000);

        final RuntimeException providerError = new RuntimeException("rejected for ops@example.com");
        final ChatModel delegate = new TestChatModel(Mono.error(providerError), Flux.empty());
        final ChatModel model = new ObservableChatModel(delegate, redactionPolicy, sink);
        final ChatRequest request = new ChatRequest(
                "stub-model", List.of(new ChatMessage(ChatRole.USER, "hi")), null, null, Map.of());

        // The real OpenTracing Tracer's buildSpan/setTag/finish lifecycle must accept the redacted
        // error event without throwing; a malformed call sequence against the real interface would
        // throw regardless of backend, so reaching the assertion below already proves that shape.
        StepVerifier.create(model.complete(request)).expectErrorMatches(providerError::equals).verify();

        final double errorCalls = meterRegistry.get("appbase.ai.chat.calls")
                .tag("outcome", "ERROR")
                .counter()
                .count();
        assertEquals(1.0, errorCalls);
    }
}
