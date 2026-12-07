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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

public record PipelineCapabilities(Set<PipelineCapability> supported) {
    public PipelineCapabilities {
        supported = Set.copyOf(supported);
    }

    public void requireAll(Set<PipelineCapability> required) {
        Objects.requireNonNull(required, "required");
        var missing = EnumSet.noneOf(PipelineCapability.class);
        missing.addAll(required);
        missing.removeAll(supported);
        if (!missing.isEmpty()) {
            throw new IllegalStateException("unsupported pipeline capabilities: " + missing);
        }
    }
}
