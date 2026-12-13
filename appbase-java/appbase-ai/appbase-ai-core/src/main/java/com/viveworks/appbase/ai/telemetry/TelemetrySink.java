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

/**
 * Where {@link com.viveworks.appbase.ai.ChatModel} observability lands. {@code appbase-ai-core}
 * depends only on this provider-neutral SPI; wiring it to a concrete tracer or meter registry
 * (e.g. the repository's {@code appbase-bootstrap-core} {@code TracerService}/{@code MetricService})
 * is left to the integration layer that constructs the governed decorator.
 *
 * <p>Both methods are called synchronously and are expected to be fast and non-throwing; a
 * misbehaving sink must not be allowed to affect call governance. Implementations should catch and
 * discard (or log, never rethrow) their own instrumentation-backend failures.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public interface TelemetrySink {

    /**
     * Records an already-redacted trace/log event.
     *
     * @param event the event to record
     */
    void recordEvent(RedactedEvent event);

    /**
     * Records the low-cardinality outcome of one concluded call.
     *
     * @param signal the signal to record
     */
    void recordCall(CallSignal signal);
}
