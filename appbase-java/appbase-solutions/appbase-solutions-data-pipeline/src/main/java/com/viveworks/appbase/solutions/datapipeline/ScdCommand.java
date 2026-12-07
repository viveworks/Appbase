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

package com.viveworks.appbase.solutions.datapipeline;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Atomic SCD Type-2 mutation using a half-open effective interval.
 * @author Navaneeth Mysore G
 * @param dimension dimension identity
 * @param businessKey stable business key
 * @param effectiveFrom inclusive effective start
 * @param effectiveTo exclusive effective end, empty for current
 * @param sourceEventId deterministic tie-break identity
 * @param attributes dimension attributes
 * @param delete terminal-history marker
 */
public record ScdCommand(String dimension, String businessKey, Instant effectiveFrom,
                         Optional<Instant> effectiveTo, String sourceEventId,
                         Map<String, Object> attributes, boolean delete)
{
    public ScdCommand {
        dimension = PipelineDefinition.requireText(dimension, "dimension");
        businessKey = PipelineDefinition.requireText(businessKey, "businessKey");
        effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        effectiveTo = Objects.requireNonNull(effectiveTo, "effectiveTo");
        sourceEventId = PipelineDefinition.requireText(sourceEventId, "sourceEventId");
        attributes = Map.copyOf(Objects.requireNonNull(attributes, "attributes"));
        if (effectiveTo.isPresent() && !effectiveTo.get().isAfter(effectiveFrom)) {
            throw new IllegalArgumentException("effectiveTo must be after effectiveFrom");
        }
    }
}
