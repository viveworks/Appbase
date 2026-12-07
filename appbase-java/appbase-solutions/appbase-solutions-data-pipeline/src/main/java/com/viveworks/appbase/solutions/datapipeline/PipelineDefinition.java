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

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Canonical, versioned identity for one admitted pipeline topology.
 * @author Navaneeth Mysore G
 * @param definitionVersion definition semantic version
 * @param pipelineId stable pipeline identity
 * @param sourceId selected source identity
 * @param sourceSchemaVersion source schema version
 * @param sourceSchemaFingerprint source schema fingerprint
 * @param checkpointNamespace durable checkpoint namespace
 * @param stageTables durable table identity per stage
 * @param transformVersions transform generation per stage
 * @param qualityVersion quality-policy generation
 * @param destinationGenerations destination generation by provider
 * @param checkpointAuthority durable checkpoint authority
 * @param orchestrationPolicy scheduler-facing policy
 */
public record PipelineDefinition(
        int definitionVersion,
        String pipelineId,
        String sourceId,
        int sourceSchemaVersion,
        String sourceSchemaFingerprint,
        String checkpointNamespace,
        Map<PipelineStage, String> stageTables,
        Map<PipelineStage, String> transformVersions,
        String qualityVersion,
        Map<String, Long> destinationGenerations,
        CheckpointAuthority checkpointAuthority,
        OrchestrationPolicy orchestrationPolicy)
{

    public PipelineDefinition {
        if (definitionVersion < 1 || sourceSchemaVersion < 1) {
            throw new IllegalArgumentException("definition and schema versions must be positive");
        }
        pipelineId = requireText(pipelineId, "pipelineId");
        sourceId = requireText(sourceId, "sourceId");
        sourceSchemaFingerprint = requireText(sourceSchemaFingerprint, "sourceSchemaFingerprint");
        checkpointNamespace = requireText(checkpointNamespace, "checkpointNamespace");
        qualityVersion = requireText(qualityVersion, "qualityVersion");
        checkpointAuthority = Objects.requireNonNull(checkpointAuthority, "checkpointAuthority");
        orchestrationPolicy = Objects.requireNonNull(orchestrationPolicy, "orchestrationPolicy");
        stageTables = immutableStageMap(stageTables, "stageTables");
        transformVersions = immutableStageMap(transformVersions, "transformVersions");
        destinationGenerations = immutableGenerations(destinationGenerations);
        for (PipelineStage stage : new PipelineStage[] {
                PipelineStage.BRONZE, PipelineStage.SILVER, PipelineStage.GOLD})
        {
            if (!stageTables.containsKey(stage) || !transformVersions.containsKey(stage)) {
                throw new IllegalArgumentException("missing table or transform version for " + stage);
            }
        }
    }

    /** Deterministic representation used to compare semantic identity across retries and upgrades. */
    public String canonicalForm() {
        final String tables = stageTables.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + token(entry.getValue()))
                .collect(Collectors.joining(","));
        final String transforms = transformVersions.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "=" + token(entry.getValue()))
                .collect(Collectors.joining(","));
        final String generations = new TreeMap<>(destinationGenerations).entrySet().stream()
                .map(entry -> token(entry.getKey()) + "=" + entry.getValue())
                .collect(Collectors.joining(","));
        return String.join("|", Integer.toString(definitionVersion), token(pipelineId),
                token(sourceId), Integer.toString(sourceSchemaVersion),
                token(sourceSchemaFingerprint), token(checkpointNamespace),
                tables, transforms, token(qualityVersion), generations, checkpointAuthority.name(),
                token(orchestrationPolicy.compiler()), Integer.toString(orchestrationPolicy.retryLimit()),
                Boolean.toString(orchestrationPolicy.cancellationEnabled()),
                Boolean.toString(orchestrationPolicy.backfillEnabled()));
    }

    private static Map<PipelineStage, String> immutableStageMap(
            final Map<PipelineStage, String> source, final String name)
    {
        Objects.requireNonNull(source, name);
        final Map<PipelineStage, String> copy = new EnumMap<>(PipelineStage.class);
        source.forEach((stage, value) -> copy.put(Objects.requireNonNull(stage, name + " stage"),
                requireText(value, name + " value")));
        return Map.copyOf(copy);
    }

    private static Map<String, Long> immutableGenerations(final Map<String, Long> source) {
        Objects.requireNonNull(source, "destinationGenerations");
        final Map<String, Long> copy = new TreeMap<>();
        source.forEach((destination, generation) -> {
            final String name = requireText(destination, "destination");
            if (generation == null || generation < 0) {
                throw new IllegalArgumentException("destination generation must not be negative");
            }
            copy.put(name, generation);
        });
        return Map.copyOf(copy);
    }

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static String token(final String value) {
        return value.length() + ":" + value;
    }
}
