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
import java.util.Objects;

/** Durable evidence for one committed stage boundary.
 * @author Navaneeth Mysore G
 * @param pipelineId pipeline identity
 * @param stage committed stage
 * @param runId orchestration attempt identity
 * @param inputSnapshotId committed input snapshot
 * @param outputSnapshotId committed output snapshot
 * @param transformFingerprint transform fingerprint
 * @param qualityFingerprint quality fingerprint
 * @param acceptedRows accepted row count
 * @param rejectedRows rejected row count
 * @param contentDigest output content digest
 * @param committedAt commit time
 */
public record StageReceipt(String pipelineId, PipelineStage stage, String runId,
                           String inputSnapshotId, String outputSnapshotId,
                           String transformFingerprint, String qualityFingerprint,
                           long acceptedRows, long rejectedRows, String contentDigest,
                           Instant committedAt)
{
    public StageReceipt {
        pipelineId = PipelineDefinition.requireText(pipelineId, "pipelineId");
        stage = Objects.requireNonNull(stage, "stage");
        runId = PipelineDefinition.requireText(runId, "runId");
        inputSnapshotId = PipelineDefinition.requireText(inputSnapshotId, "inputSnapshotId");
        outputSnapshotId = PipelineDefinition.requireText(outputSnapshotId, "outputSnapshotId");
        transformFingerprint = PipelineDefinition.requireText(transformFingerprint, "transformFingerprint");
        qualityFingerprint = PipelineDefinition.requireText(qualityFingerprint, "qualityFingerprint");
        contentDigest = PipelineDefinition.requireText(contentDigest, "contentDigest");
        committedAt = Objects.requireNonNull(committedAt, "committedAt");
        if (acceptedRows < 0 || rejectedRows < 0) {
            throw new IllegalArgumentException("row counts must not be negative");
        }
    }
}
