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

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Fact and dimension field mapping with stable business identities.
 * @author Navaneeth Mysore G
 * @param factTable fact table identity
 * @param factFields fact fields
 * @param dimensionBusinessKeys stable business-key fields by dimension
 */
public record DimensionalMapping(String factTable, List<String> factFields,
                                 Map<String, List<String>> dimensionBusinessKeys)
{
    public DimensionalMapping {
        factTable = PipelineDefinition.requireText(factTable, "factTable");
        factFields = List.copyOf(Objects.requireNonNull(factFields, "factFields"));
        if (factFields.isEmpty()) {
            throw new IllegalArgumentException("factFields must not be empty");
        }
        dimensionBusinessKeys = Map.copyOf(Objects.requireNonNull(
                dimensionBusinessKeys, "dimensionBusinessKeys"));
        if (dimensionBusinessKeys.isEmpty() ||
                dimensionBusinessKeys.values().stream().anyMatch(List::isEmpty))
        {
            throw new IllegalArgumentException("each dimension requires a stable business key");
        }
    }
}
