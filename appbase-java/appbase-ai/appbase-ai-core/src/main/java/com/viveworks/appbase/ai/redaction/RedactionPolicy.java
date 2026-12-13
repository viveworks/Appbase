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

package com.viveworks.appbase.ai.redaction;

/**
 * Turns caller- or provider-supplied text into a string safe to place in a trace event, a metric
 * tag, or a captured log line. A {@link RedactionPolicy} never governs what is sent to the provider
 * or returned to the real caller; {@code appbase-ai-core}'s governed decorators apply it only to the
 * side-channel copies they emit for observability, never to the request or response they actually
 * deliver.
 *
 * <p>Implementations must fail closed: on any internal error, or on input too large to scan safely,
 * {@link #redact(String)} returns a fixed, non-sensitive marker rather than throwing or returning the
 * unredacted input. A redaction failure must never result in raw content reaching a sink.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
@FunctionalInterface
public interface RedactionPolicy {

    /**
     * Redacts {@code text} for safe use in telemetry or logs.
     *
     * @param text the text to redact, or {@code null}
     * @return the redacted text, or {@code null} if {@code text} was {@code null}
     */
    String redact(String text);
}
