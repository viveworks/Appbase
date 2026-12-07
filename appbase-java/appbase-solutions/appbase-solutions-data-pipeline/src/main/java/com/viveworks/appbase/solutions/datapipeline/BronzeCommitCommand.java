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

/** Definition-derived immutable bronze write command.
 *
 * <p>The package-private constructor ensures application callers cannot choose a checkpoint
 * namespace or destination table. Only {@link BronzeIngestion} derives these values from an
 * admitted pipeline definition.</p>
 * @author Navaneeth Mysore G
 */
public final class BronzeCommitCommand {
    private final String pipelineId;
    private final String runId;
    private final String destinationTable;
    private final String checkpointNamespace;
    private final String transformFingerprint;
    private final PipelineRow row;

    BronzeCommitCommand(final String pipelineId, final String runId,
                        final String destinationTable, final String checkpointNamespace,
                        final String transformFingerprint, final PipelineRow row)
    {
        this.pipelineId = PipelineDefinition.requireText(pipelineId, "pipelineId");
        this.runId = PipelineDefinition.requireText(runId, "runId");
        this.destinationTable = PipelineDefinition.requireText(destinationTable, "destinationTable");
        this.checkpointNamespace = PipelineDefinition.requireText(
                checkpointNamespace, "checkpointNamespace");
        this.transformFingerprint = PipelineDefinition.requireText(
                transformFingerprint, "transformFingerprint");
        this.row = Objects.requireNonNull(row, "row");
    }

    public String pipelineId() {
        return pipelineId;
    }

    public String runId() {
        return runId;
    }

    public String destinationTable() {
        return destinationTable;
    }

    public String checkpointNamespace() {
        return checkpointNamespace;
    }

    public String transformFingerprint() {
        return transformFingerprint;
    }

    public PipelineRow row() {
        return row;
    }
}
