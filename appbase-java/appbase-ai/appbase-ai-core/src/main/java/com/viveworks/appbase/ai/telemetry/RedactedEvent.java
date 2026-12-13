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

import java.util.Objects;

/**
 * A single trace/log-worthy moment in a {@link com.viveworks.appbase.ai.ChatModel} call, already
 * redacted by the caller before it reaches a {@link TelemetrySink}; a sink never redacts on its own
 * behalf.
 *
 * @param stage             which point in the call this event was captured at
 * @param redactedSummary   the already-redacted text to trace or log; never the raw request,
 *                         response, chunk, or error content
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record RedactedEvent(EventStage stage, String redactedSummary) {

    public RedactedEvent {
        Objects.requireNonNull(stage, "stage must not be null");
        Objects.requireNonNull(redactedSummary, "redactedSummary must not be null");
    }
}
