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

package com.viveworks.appbase.bootstrap.core.ai;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.core.read.ListAppender;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.governance.ChatTelemetryEvent;
import com.viveworks.appbase.core.service.log.LogService;
import com.viveworks.appbase.core.service.metric.MetricService;
import com.viveworks.appbase.core.service.tracer.TracerService;
import io.jaegertracing.internal.JaegerSpan;
import io.jaegertracing.internal.JaegerTracer;
import io.jaegertracing.internal.LogData;
import io.jaegertracing.internal.reporters.InMemoryReporter;
import io.jaegertracing.internal.samplers.ConstSampler;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentracing.Scope;
import io.opentracing.Span;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Acceptance coverage for safe bootstrap telemetry sinks.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class AppbaseChatTelemetryTest {
    private static final List<String> SEEDED_PII = List.of(
            "alice@example.com", "+1-416-555-0100", "123-45-6789",
            "sk-secret-never-emit");

    @Test
    void test_AC3294_1_metrics_spans_and_logs_contain_only_allowlisted_observation_data() {
        try (TelemetryFixture fixture = new TelemetryFixture()) {
            final AppbaseChatTelemetry telemetry = fixture.telemetry(
                    Set.of("openai"), Set.of("gpt-4o-mini"));
            assertThrows(IllegalArgumentException.class,
                    () -> event("alice@example.com", "model"));
            assertThrows(IllegalArgumentException.class,
                    () -> event("+1-416-555-0100", "model"));

            final Span ambient = fixture.tracer.buildSpan("ambient-test-only").start()
                    .setBaggageItem("raw-secret", "sk-secret-never-emit");
            MDC.put("raw-email", "alice@example.com");
            try {
                try (Scope ignored = fixture.tracer.activateSpan(ambient)) {
                    telemetry.record(event("123-45-6789", "sk-secret-never-emit"));
                }
                assertEquals("alice@example.com", MDC.get("raw-email"));

                assertEquals(4, fixture.registry.getMeters().size());
                assertEquals(1.0, fixture.registry.get(AppbaseChatTelemetry.REQUESTS_METRIC)
                        .tags("provider", "other", "model", "other",
                                "operation", "complete", "outcome", "error")
                        .counter().count());
                assertEquals(42.0, fixture.registry.get(AppbaseChatTelemetry.LATENCY_METRIC)
                        .tags("provider", "other", "model", "other",
                                "operation", "complete", "outcome", "error")
                        .timer().totalTime(TimeUnit.MILLISECONDS));
                assertEquals(7.0, fixture.registry.get(AppbaseChatTelemetry.TOKENS_METRIC)
                        .tag("type", "input").counter().count());
                assertEquals(11.0, fixture.registry.get(AppbaseChatTelemetry.TOKENS_METRIC)
                        .tag("type", "output").counter().count());

                final List<JaegerSpan> spans = fixture.reporter.getSpans();
                assertEquals(1, spans.size());
                final JaegerSpan span = spans.get(0);
                assertEquals(AppbaseChatTelemetry.SPAN_NAME, span.getOperationName());
                final Set<String> appbaseTags = span.getTags().keySet().stream()
                        .filter(key -> key.startsWith("appbase.ai."))
                        .collect(Collectors.toSet());
                assertEquals(Set.of("appbase.ai.provider", "appbase.ai.model",
                                "appbase.ai.operation", "appbase.ai.outcome",
                                "appbase.ai.latency_nanos", "appbase.ai.input_tokens",
                                "appbase.ai.output_tokens"),
                        appbaseTags);
                assertTrue(span.getTags().keySet().stream().allMatch(key ->
                        key.startsWith("appbase.ai.") ||
                                Set.of("sampler.type", "sampler.param").contains(key)));
                assertEquals("other", span.getTags().get("appbase.ai.provider"));
                assertEquals("other", span.getTags().get("appbase.ai.model"));
                assertEquals("error", span.getTags().get("appbase.ai.outcome"));
                assertEquals(42_000_000L, span.getTags().get("appbase.ai.latency_nanos"));
                assertTrue(span.getLogs() == null || span.getLogs().isEmpty());
                assertEquals(0, span.context().baggageCount());

                assertEquals(1, fixture.appender.list.size());
                final ILoggingEvent loggingEvent = fixture.appender.list.get(0);
                assertEquals(AppbaseChatTelemetry.LOG_MESSAGE, loggingEvent.getMessage());
                assertEquals(AppbaseChatTelemetry.LOG_MESSAGE, loggingEvent.getFormattedMessage());
                assertNull(loggingEvent.getArgumentArray());
                assertNull(loggingEvent.getThrowableProxy());
                assertTrue(loggingEvent.getMDCPropertyMap().isEmpty());
                assertTrue(loggingEvent.getKeyValuePairs() == null ||
                        loggingEvent.getKeyValuePairs().isEmpty());

                final String capturedSinks = capturedSinks(
                        fixture.registry, spans, fixture.appender.list);
                SEEDED_PII.forEach(seed -> assertFalse(capturedSinks.contains(seed), seed));
            } finally {
                MDC.clear();
                ambient.finish();
            }
        }
    }

    @Test
    void test_AC3294_1_many_untrusted_dimensions_collapse_to_one_bounded_series() {
        try (TelemetryFixture fixture = new TelemetryFixture()) {
            final AppbaseChatTelemetry telemetry = fixture.telemetry(
                    Set.of("openai"), Set.of("gpt-4o-mini"));

            for (int index = 0; index < 128; index++) {
                telemetry.record(new ChatTelemetryEvent("provider-" + index, "model-" + index,
                        ChatTelemetryEvent.Operation.STREAM, ChatTelemetryEvent.Outcome.SUCCESS,
                        index, Optional.empty()));
            }

            assertEquals(1, fixture.registry.find(AppbaseChatTelemetry.REQUESTS_METRIC)
                    .counters().size());
            assertEquals(1, fixture.registry.find(AppbaseChatTelemetry.LATENCY_METRIC)
                    .timers().size());
            assertEquals(128.0, fixture.registry.get(AppbaseChatTelemetry.REQUESTS_METRIC)
                    .tags("provider", "other", "model", "other",
                            "operation", "stream", "outcome", "success")
                    .counter().count());
            assertEquals(128, fixture.reporter.getSpans().size());
            assertTrue(fixture.reporter.getSpans().stream().allMatch(span ->
                    "other".equals(span.getTags().get("appbase.ai.provider")) &&
                            "other".equals(span.getTags().get("appbase.ai.model"))));
            assertEquals(128, fixture.appender.list.size());
        }
    }

    @Test
    void test_AC3294_1_public_dimension_allowlists_are_validated_and_capped() {
        final Set<String> atLimit = IntStream.range(0, AppbaseChatTelemetry.MAX_ALLOWLIST_SIZE)
                .mapToObj(index -> "value-" + index)
                .collect(Collectors.toSet());
        final Set<String> tooMany = IntStream.range(0, AppbaseChatTelemetry.MAX_ALLOWLIST_SIZE + 1)
                .mapToObj(index -> "value-" + index)
                .collect(Collectors.toSet());
        try (TelemetryFixture fixture = new TelemetryFixture()) {
            fixture.telemetry(atLimit, Set.of("model"));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.telemetry(tooMany, Set.of("model")));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.telemetry(Set.of("provider/invalid"), Set.of("model")));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.telemetry(Set.of("provider"), Set.of("api-key-live")));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.telemetry(Set.of("sk-live"), Set.of("model")));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.telemetry(Set.of("other"), Set.of("model")));
        }
    }

    private static ChatTelemetryEvent event(final String provider, final String model) {
        return new ChatTelemetryEvent(provider, model, ChatTelemetryEvent.Operation.COMPLETE,
                ChatTelemetryEvent.Outcome.ERROR, 42_000_000L,
                Optional.of(new TokenUsage(7, 11)));
    }

    private static String capturedSinks(final SimpleMeterRegistry registry,
                                        final List<JaegerSpan> spans,
                                        final List<ILoggingEvent> events)
    {
        final StringBuilder captured = new StringBuilder();
        for (Meter meter : registry.getMeters()) {
            captured.append(meter.getId().getName()).append(meter.getId().getTags());
            meter.measure().forEach(measurement -> captured.append(measurement.getStatistic())
                    .append(measurement.getValue()));
        }
        for (JaegerSpan span : spans) {
            captured.append(span.getOperationName()).append(span.getTags());
            final List<LogData> logs = span.getLogs();
            if (logs != null) {
                for (LogData log : logs) {
                    captured.append(log.getMessage()).append(log.getFields());
                }
            }
            for (Map.Entry<String, String> baggage : span.context().baggageItems()) {
                captured.append(baggage.getKey()).append(baggage.getValue());
            }
        }
        for (ILoggingEvent event : events) {
            captured.append(event.getMessage()).append(event.getFormattedMessage())
                    .append(Arrays.toString(event.getArgumentArray()))
                    .append(event.getMDCPropertyMap()).append(event.getKeyValuePairs());
            appendThrowable(captured, event.getThrowableProxy());
        }
        assertTrue(captured.length() > 0);
        return captured.toString();
    }

    private static void appendThrowable(final StringBuilder captured,
                                        final IThrowableProxy throwable)
    {
        if (throwable == null) {
            return;
        }
        captured.append(throwable.getClassName()).append(throwable.getMessage());
        final StackTraceElementProxy[] stack = throwable.getStackTraceElementProxyArray();
        if (stack != null) {
            Arrays.stream(stack).forEach(frame -> captured.append(frame.getSTEAsString()));
        }
        appendThrowable(captured, throwable.getCause());
        final IThrowableProxy[] suppressed = throwable.getSuppressed();
        if (suppressed != null) {
            Arrays.stream(suppressed).forEach(value -> appendThrowable(captured, value));
        }
    }

    private static final class TelemetryFixture implements AutoCloseable {
        private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
        private final InMemoryReporter reporter = new InMemoryReporter();
        private final JaegerTracer tracer = new JaegerTracer.Builder("appbase-ai-test")
                .withSampler(new ConstSampler(true))
                .withReporter(reporter)
                .build();
        private final LoggerContext loggerContext =
                (LoggerContext) LoggerFactory.getILoggerFactory();
        private final Logger logger = loggerContext.getLogger(
                AppbaseChatTelemetry.class.getName() + ".test." + UUID.randomUUID());
        private final ListAppender<ILoggingEvent> appender = new SnapshotListAppender();
        private final Level previousLevel;
        private final boolean previousAdditive;

        private TelemetryFixture() {
            previousLevel = logger.getLevel();
            previousAdditive = logger.isAdditive();
            logger.setLevel(Level.INFO);
            logger.setAdditive(false);
            appender.setContext(loggerContext);
            appender.start();
            logger.addAppender(appender);
        }

        private AppbaseChatTelemetry telemetry(final Set<String> providers,
                                               final Set<String> models)
        {
            final MetricService metricService = mock(MetricService.class);
            final TracerService tracerService = mock(TracerService.class);
            final LogService logService = mock(LogService.class);
            when(metricService.getCompositeMeterRegistry()).thenReturn(registry);
            when(tracerService.getTracer()).thenReturn(tracer);
            when(logService.getLogger(AppbaseChatTelemetry.class)).thenReturn(logger);
            return new AppbaseChatTelemetry(metricService, tracerService, logService,
                    providers, models);
        }

        @Override
        public void close() {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            logger.setAdditive(previousAdditive);
            appender.stop();
            tracer.close();
            registry.close();
        }
    }

    private static final class SnapshotListAppender extends ListAppender<ILoggingEvent> {
        @Override
        protected void append(final ILoggingEvent event) {
            event.prepareForDeferredProcessing();
            super.append(event);
        }
    }
}
