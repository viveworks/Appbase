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
 * Which point in a {@link com.viveworks.appbase.ai.ChatModel} call a {@link RedactedEvent} was
 * captured at. A fixed, low-cardinality set by construction, so it is always safe to use as a trace
 * or log field value.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public enum EventStage {

    /** Captured just before the delegate is invoked. */
    REQUEST,

    /** Captured for a non-terminal streamed chunk. */
    CHUNK,

    /** Captured for a successful completion or a stream's terminal chunk. */
    RESPONSE,

    /** Captured when the delegate, or governance ahead of it, signalled an error. */
    ERROR,

    /** Captured when the subscriber cancelled while the call was in flight. */
    CANCELLED
}
