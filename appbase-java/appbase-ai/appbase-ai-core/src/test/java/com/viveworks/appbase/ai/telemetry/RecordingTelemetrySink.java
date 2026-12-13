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

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A {@link TelemetrySink} test double that records everything it is given, in order. */
final class RecordingTelemetrySink implements TelemetrySink {

    private final List<RedactedEvent> events = new CopyOnWriteArrayList<>();
    private final List<CallSignal> calls = new CopyOnWriteArrayList<>();

    @Override
    public void recordEvent(final RedactedEvent event) {
        events.add(event);
    }

    @Override
    public void recordCall(final CallSignal signal) {
        calls.add(signal);
    }

    List<RedactedEvent> events() {
        return Collections.unmodifiableList(events);
    }

    List<CallSignal> calls() {
        return Collections.unmodifiableList(calls);
    }
}
