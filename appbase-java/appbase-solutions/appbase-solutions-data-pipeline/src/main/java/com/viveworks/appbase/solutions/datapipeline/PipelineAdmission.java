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

import java.util.Map;
import java.util.Set;

/** Fail-closed compatibility and capability gate for pipeline startup.
 * @author Navaneeth Mysore G
 */
public final class PipelineAdmission {
    public static final Set<String> KNOWN_CONFIGURATION_FIELDS = Set.of(
            "definitionVersion", "pipelineId", "sourceId", "sourceSchemaVersion",
            "sourceSchemaFingerprint", "checkpointNamespace", "stageTables",
            "transformVersions", "qualityVersion", "destinationGenerations",
            "checkpointAuthority", "orchestrationPolicy");

    private static final Set<String> FORBIDDEN_ARTIFACT_FRAGMENTS = Set.of(
            "appbase-paas", "appbase-saas", "closed-source", "proprietary");

    private PipelineAdmission() {
    }

    /**
     * Validates and returns an admitted definition.
     * @param request definition and compatibility evidence
     * @return the admitted definition
     * @throws PipelineAdmissionException when any fail-closed rule is violated
     */
    public static PipelineDefinition admit(final PipelineAdmissionRequest request) {
        final PipelineDefinition definition = request.definition();
        request.suppliedConfigurationFields().stream()
                .filter(field -> !KNOWN_CONFIGURATION_FIELDS.contains(field))
                .findFirst()
                .ifPresent(field -> fail(AdmissionFailureCode.UNKNOWN_FIELD,
                        "unknown configuration field: " + field));
        if (definition.checkpointAuthority() == CheckpointAuthority.CALLER ||
                definition.checkpointAuthority() == CheckpointAuthority.ORCHESTRATOR)
        {
            fail(AdmissionFailureCode.CALLER_CHECKPOINT_AUTHORITY,
                    "checkpoint authority must be table commit evidence or durable reconciliation");
        }
        if (!request.backendCapabilities().supportsRequiredPipelineSemantics()) {
            fail(AdmissionFailureCode.MISSING_ATOMICITY,
                    "backend cannot prove atomic publication, checkpoint coupling and idempotent replay");
        }
        request.dependencyCoordinates().stream()
                .filter(PipelineAdmission::isForbiddenDependency)
                .findFirst()
                .ifPresent(coordinate -> fail(AdmissionFailureCode.FORBIDDEN_DEPENDENCY,
                        "closed-source dependency is forbidden: " + coordinate));
        request.previousDefinition().ifPresent(previous -> checkCompatibility(previous, definition));
        return definition;
    }

    private static void checkCompatibility(final PipelineDefinition previous,
                                           final PipelineDefinition candidate)
    {
        if (!previous.pipelineId().equals(candidate.pipelineId())) {
            return;
        }
        if (previous.sourceSchemaVersion() == candidate.sourceSchemaVersion() &&
                !previous.sourceSchemaFingerprint().equals(candidate.sourceSchemaFingerprint()))
        {
            fail(AdmissionFailureCode.INCOMPATIBLE_SCHEMA,
                    "schema bytes changed without a schema-version change");
        }
        if (candidate.definitionVersion() < previous.definitionVersion()) {
            fail(AdmissionFailureCode.SEMANTIC_IDENTITY_REUSE,
                    "pipeline definition version cannot move backwards");
        }
        if (candidate.definitionVersion() == previous.definitionVersion() &&
                !candidate.canonicalForm().equals(previous.canonicalForm()))
        {
            fail(AdmissionFailureCode.SEMANTIC_IDENTITY_REUSE,
                    "a definition identity cannot be reused with different semantics");
        }
        for (Map.Entry<String, Long> entry : previous.destinationGenerations().entrySet()) {
            final Long candidateGeneration = candidate.destinationGenerations().get(entry.getKey());
            if (candidateGeneration != null && candidateGeneration < entry.getValue()) {
                fail(AdmissionFailureCode.GENERATION_ROLLBACK,
                        "destination generation cannot move backwards: " + entry.getKey());
            }
        }
    }

    private static boolean isForbiddenDependency(final String coordinate) {
        final String normalized = coordinate.toLowerCase();
        return FORBIDDEN_ARTIFACT_FRAGMENTS.stream().anyMatch(normalized::contains);
    }

    private static void fail(final AdmissionFailureCode code, final String message) {
        throw new PipelineAdmissionException(code, message);
    }
}
