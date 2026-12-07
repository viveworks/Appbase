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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Definition-authoritative raw-to-bronze ingestion path.
 * @author Navaneeth Mysore G
 */
public final class BronzeIngestion {
    private BronzeIngestion() {
    }

    /** Reads, transforms, and commits one bounded source batch.
     * @param definition admitted pipeline definition
     * @param connector selected connector
     * @param request bounded read request
     * @param transform versioned raw-to-bronze transform
     * @param store atomic bronze store
     * @return immutable outcomes in source order
     */
    public static List<BronzeCommitResult> ingest(
            final PipelineDefinition definition,
            final SourceConnector connector,
            final SourceReadRequest request,
            final DataPipelineTransform transform,
            final BronzeStore store)
    {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(connector, "connector");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(transform, "transform");
        Objects.requireNonNull(store, "store");
        if (!definition.sourceId().equals(connector.id())) {
            throw new IllegalArgumentException("selected source does not match admitted definition");
        }
        if (!store.capabilities().supportsRequiredPipelineSemantics()) {
            throw new PipelineAdmissionException(AdmissionFailureCode.MISSING_ATOMICITY,
                    "bronze store cannot prove atomic checkpoint coupling and idempotent replay");
        }
        request.priorCheckpoint().ifPresent(checkpoint -> {
            if (!definition.checkpointNamespace().equals(checkpoint.namespace())) {
                throw new IllegalArgumentException("checkpoint namespace does not match admitted definition");
            }
        });

        final SourceBatch batch = connector.read(request);
        final List<BronzeCommitResult> results = new ArrayList<>();
        for (PipelineRow sourceRow : batch.rows()) {
            if (sourceRow.schemaVersion() != definition.sourceSchemaVersion()) {
                throw new IllegalArgumentException("source row schema version is not admitted");
            }
            final PipelineRow bronzeRow = Objects.requireNonNull(
                    transform.transform(PipelineStage.RAW, PipelineStage.BRONZE, sourceRow),
                    "transformed row");
            requireStableIdentity(sourceRow, bronzeRow);
            final BronzeCommitCommand command = new BronzeCommitCommand(
                    definition.pipelineId(), request.runId(),
                    definition.stageTables().get(PipelineStage.BRONZE),
                    definition.checkpointNamespace(),
                    definition.transformVersions().get(PipelineStage.BRONZE), bronzeRow);
            results.add(Objects.requireNonNull(store.commit(command), "commit result"));
        }
        return List.copyOf(results);
    }

    private static void requireStableIdentity(final PipelineRow source, final PipelineRow transformed) {
        if (!source.eventId().equals(transformed.eventId()) ||
                !source.sourcePartition().equals(transformed.sourcePartition()) ||
                !source.sourcePosition().equals(transformed.sourcePosition()))
        {
            throw new IllegalArgumentException("transform must preserve stable source identity");
        }
    }
}
