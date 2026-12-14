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

import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.governance.ChatTelemetry;
import com.viveworks.appbase.ai.governance.ChatTelemetryEvent;
import com.viveworks.appbase.core.service.log.LogService;
import com.viveworks.appbase.core.service.metric.MetricService;
import com.viveworks.appbase.core.service.tracer.TracerService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.opentracing.Span;
import io.opentracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.MDC;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Bridges content-free chat observations to Appbase metrics, tracing, and logging services.
 *
 * <p>The adapter deliberately emits only the closed event dimensions and numeric measurements.
 * Prompts, completions, errors, metadata, headers, credentials, and request identifiers cannot be
 * supplied through {@link ChatTelemetryEvent} and are never added from ambient context.</p>
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AppbaseChatTelemetry implements ChatTelemetry {
    /** Maximum number of explicitly permitted values in each public dimension allowlist. */
    public static final int MAX_ALLOWLIST_SIZE = 32;

    static final String REQUESTS_METRIC = "appbase.ai.chat.requests";
    static final String LATENCY_METRIC = "appbase.ai.chat.latency";
    static final String TOKENS_METRIC = "appbase.ai.chat.tokens";
    static final String SPAN_NAME = "appbase.ai.chat";
    static final String LOG_MESSAGE = "Appbase AI chat observation recorded";
    static final String OTHER_DIMENSION = "other";

    private static final Pattern DIMENSION = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern SECRET_LIKE = Pattern.compile(
            "(?i)(secret|token|password|passwd|credential|bearer|api[-_.]?key|^sk[-_.])");

    private final MeterRegistry meterRegistry;
    private final Tracer tracer;
    private final Logger logger;
    private final Set<String> allowedProviders;
    private final Set<String> allowedModels;

    /**
     * Creates a telemetry adapter backed by the services already managed by bootstrap-core.
     * Values absent from either finite allowlist are emitted as {@value #OTHER_DIMENSION}.
     *
     * @param metricService Appbase Micrometer registry owner
     * @param tracerService Appbase OpenTracing tracer owner
     * @param logService Appbase SLF4J logger owner
     * @param allowedProviders provider tag allowlist, at most {@value #MAX_ALLOWLIST_SIZE} values
     * @param allowedModels model tag allowlist, at most {@value #MAX_ALLOWLIST_SIZE} values
     */
    public AppbaseChatTelemetry(final MetricService metricService,
                                final TracerService tracerService,
                                final LogService logService,
                                final Set<String> allowedProviders,
                                final Set<String> allowedModels)
    {
        meterRegistry = Objects.requireNonNull(metricService, "metricService")
                .getCompositeMeterRegistry();
        tracer = Objects.requireNonNull(tracerService, "tracerService").getTracer();
        logger = Objects.requireNonNull(logService, "logService").getLogger(getClass());
        Objects.requireNonNull(meterRegistry, "metricService composite meter registry");
        Objects.requireNonNull(tracer, "tracerService tracer");
        Objects.requireNonNull(logger, "logService logger");
        this.allowedProviders = validateAllowlist(allowedProviders, "allowedProviders");
        this.allowedModels = validateAllowlist(allowedModels, "allowedModels");
    }

    /** {@inheritDoc} */
    @Override
    public void record(final ChatTelemetryEvent event) {
        Objects.requireNonNull(event, "event");
        final String provider = allow(event.provider(), allowedProviders);
        final String model = allow(event.model(), allowedModels);
        final Tags tags = Tags.of(
                "provider", provider,
                "model", model,
                "operation", dimension(event.operation()),
                "outcome", dimension(event.outcome()));

        meterRegistry.counter(REQUESTS_METRIC, tags).increment();
        meterRegistry.timer(LATENCY_METRIC, tags)
                .record(event.latencyNanos(), TimeUnit.NANOSECONDS);
        event.usage().ifPresent(usage -> recordUsage(tags, usage));

        final Span span = tracer.buildSpan(SPAN_NAME).ignoreActiveSpan().start();
        try {
            span.setTag("appbase.ai.provider", provider);
            span.setTag("appbase.ai.model", model);
            span.setTag("appbase.ai.operation", dimension(event.operation()));
            span.setTag("appbase.ai.outcome", dimension(event.outcome()));
            span.setTag("appbase.ai.latency_nanos", event.latencyNanos());
            event.usage().ifPresent(usage -> setUsageTags(span, usage));
        } finally {
            span.finish();
        }

        logWithoutAmbientContext();
    }

    private void recordUsage(final Tags tags, final TokenUsage usage) {
        meterRegistry.counter(TOKENS_METRIC, tags.and("type", "input"))
                .increment(usage.inputTokens());
        meterRegistry.counter(TOKENS_METRIC, tags.and("type", "output"))
                .increment(usage.outputTokens());
    }

    private static void setUsageTags(final Span span, final TokenUsage usage) {
        span.setTag("appbase.ai.input_tokens", usage.inputTokens());
        span.setTag("appbase.ai.output_tokens", usage.outputTokens());
    }

    private static String dimension(final Enum<?> value) {
        return value.name().toLowerCase(java.util.Locale.ROOT);
    }

    private static String allow(final String value, final Set<String> allowlist) {
        return allowlist.contains(value) ? value : OTHER_DIMENSION;
    }

    private void logWithoutAmbientContext() {
        final Map<String, String> context = MDC.getCopyOfContextMap();
        try {
            MDC.clear();
            logger.info(LOG_MESSAGE);
        } finally {
            if (context == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(context);
            }
        }
    }

    private static Set<String> validateAllowlist(final Set<String> values, final String name) {
        final Set<String> copy = Set.copyOf(Objects.requireNonNull(values, name));
        if (copy.size() > MAX_ALLOWLIST_SIZE) {
            throw new IllegalArgumentException(name + " must contain at most " + MAX_ALLOWLIST_SIZE + " values");
        }
        for (String value : copy) {
            if (!DIMENSION.matcher(value).matches()) {
                throw new IllegalArgumentException(name + " contains an invalid dimension");
            }
            if (OTHER_DIMENSION.equals(value) || SECRET_LIKE.matcher(value).find()) {
                throw new IllegalArgumentException(name + " contains a reserved or secret-like dimension");
            }
        }
        return copy;
    }
}
