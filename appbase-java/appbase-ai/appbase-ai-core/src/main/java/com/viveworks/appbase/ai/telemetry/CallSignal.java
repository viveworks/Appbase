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

import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.Usage;

import java.time.Duration;
import java.util.Objects;

/**
 * The low-cardinality metric summary of one concluded {@link com.viveworks.appbase.ai.ChatModel}
 * call. {@code provider} and {@code model} are bounded-cardinality labels; {@code usage} carries
 * measurements, never used as a tag value itself.
 *
 * @param provider     the provider name, e.g. {@code "openai"} or {@code "anthropic"}; never blank
 * @param model        the provider-neutral model identifier the call requested; never blank
 * @param outcome      how the call concluded
 * @param latency      wall-clock time from the delegate invocation to this outcome; never negative
 * @param usage        the usage to record, or {@code null} if none is known for this outcome (e.g.
 *                    an error or a cancellation before any usage was reported)
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record CallSignal(String provider, String model, CallOutcome outcome, Duration latency, Usage usage) {

    public CallSignal {
        Objects.requireNonNull(provider, "provider must not be null");
        Objects.requireNonNull(model, "model must not be null");
        Objects.requireNonNull(outcome, "outcome must not be null");
        Objects.requireNonNull(latency, "latency must not be null");
        if (provider.isBlank()) {
            throw new ChatValidationException("provider", "must not be blank");
        }
        if (model.isBlank()) {
            throw new ChatValidationException("model", "must not be blank");
        }
        if (latency.isNegative()) {
            throw new ChatValidationException("latency", "must not be negative");
        }
    }
}
