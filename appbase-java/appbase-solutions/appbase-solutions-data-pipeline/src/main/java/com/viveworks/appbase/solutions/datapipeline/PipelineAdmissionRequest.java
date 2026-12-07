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

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** All evidence required to admit a pipeline definition.
 * @author Navaneeth Mysore G
 * @param definition candidate definition
 * @param previousDefinition prior definition for compatibility checks
 * @param backendCapabilities selected provider guarantees
 * @param suppliedConfigurationFields fields present in configuration
 * @param dependencyCoordinates runtime dependency coordinates
 */
public record PipelineAdmissionRequest(PipelineDefinition definition,
                                       Optional<PipelineDefinition> previousDefinition,
                                       BackendCapabilities backendCapabilities,
                                       Set<String> suppliedConfigurationFields,
                                       Set<String> dependencyCoordinates)
{
    public PipelineAdmissionRequest {
        definition = Objects.requireNonNull(definition, "definition");
        previousDefinition = Objects.requireNonNull(previousDefinition, "previousDefinition");
        backendCapabilities = Objects.requireNonNull(backendCapabilities, "backendCapabilities");
        suppliedConfigurationFields = Set.copyOf(Objects.requireNonNull(
                suppliedConfigurationFields, "suppliedConfigurationFields"));
        dependencyCoordinates = Set.copyOf(Objects.requireNonNull(
                dependencyCoordinates, "dependencyCoordinates"));
    }
}
