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

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.opentracing.Span;
import io.opentracing.Tracer;

import java.util.Locale;
import java.util.Objects;

/**
 * An integration fixture, not production code: a {@link TelemetrySink} backed by exactly the types
 * the repository's {@code appbase-bootstrap-core} {@code MetricService}/{@code TracerService} expose
 * ({@code getCompositeMeterRegistry()} returns a {@link MeterRegistry}, {@code getTracer()} returns a
 * {@link Tracer}), proving {@code ObservableChatModel}'s SPI composes with those real conventions
 * without {@code appbase-ai-core} itself depending on {@code appbase-bootstrap-core}.
 */
final class MicrometerOpenTracingTelemetrySink implements TelemetrySink {

    private final MeterRegistry meterRegistry;
    private final Tracer tracer;

    MicrometerOpenTracingTelemetrySink(final MeterRegistry meterRegistry, final Tracer tracer) {
        this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
        this.tracer = Objects.requireNonNull(tracer, "tracer must not be null");
    }

    @Override
    public void recordEvent(final RedactedEvent event) {
        final String operationName = "appbase.ai.chat." + event.stage().name().toLowerCase(Locale.ROOT);
        final Span span = tracer.buildSpan(operationName).start();
        try {
            span.setTag("appbase.ai.event.summary", event.redactedSummary());
        } finally {
            span.finish();
        }
    }

    @Override
    public void recordCall(final CallSignal signal) {
        Counter.builder("appbase.ai.chat.calls")
                .tag("provider", signal.provider())
                .tag("model", signal.model())
                .tag("outcome", signal.outcome().name())
                .register(meterRegistry)
                .increment();
        Timer.builder("appbase.ai.chat.latency")
                .tag("provider", signal.provider())
                .tag("outcome", signal.outcome().name())
                .register(meterRegistry)
                .record(signal.latency());
    }
}
