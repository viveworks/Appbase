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

package com.viveworks.appbase.ai.governance;

import com.viveworks.appbase.ai.TokenUsage;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Content-free, low-cardinality chat observation. It deliberately has no request identifier,
 * prompt, completion, error text, headers, metadata, or credentials field.
 *
 * @author Navaneeth Mysore G
 * @param provider bounded provider dimension
 * @param model bounded model dimension
 * @param operation closed operation dimension
 * @param outcome closed outcome dimension
 * @param latencyNanos elapsed monotonic time
 * @param usage terminal usage, when supplied by the provider
 * @since 2.0.0
 */
public record ChatTelemetryEvent(String provider, String model, Operation operation,
                                 Outcome outcome, long latencyNanos,
                                 Optional<TokenUsage> usage)
{
    private static final Pattern DIMENSION = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** Validates the bounded observation contract. */
    public ChatTelemetryEvent {
        if (provider == null || !DIMENSION.matcher(provider).matches() ||
                model == null || !DIMENSION.matcher(model).matches())
        {
            throw new IllegalArgumentException("provider and model must be bounded dimensions");
        }
        if (operation == null || outcome == null || usage == null || latencyNanos < 0) {
            throw new IllegalArgumentException("observation fields must be present and bounded");
        }
    }

    /** Closed operation names used as metrics and trace dimensions. */
    public enum Operation { COMPLETE, STREAM }

    /** Closed terminal outcomes used as metrics and trace dimensions. */
    public enum Outcome { SUCCESS, ERROR, CANCELLED }
}
