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

/** Checkpoint movement tied to a durable bronze commit or reconciliation receipt.
 * @author Navaneeth Mysore G
 * @param namespace checkpoint namespace
 * @param sourcePartition source partition
 * @param sourcePosition committed source position
 * @param bronzeSnapshotId coupled bronze snapshot
 * @param authority durable evidence authority
 * @param committedAt commit time
 */
public record CheckpointReceipt(String namespace, String sourcePartition, String sourcePosition,
                                String bronzeSnapshotId, CheckpointAuthority authority,
                                Instant committedAt)
{
    public CheckpointReceipt {
        namespace = PipelineDefinition.requireText(namespace, "namespace");
        sourcePartition = PipelineDefinition.requireText(sourcePartition, "sourcePartition");
        sourcePosition = PipelineDefinition.requireText(sourcePosition, "sourcePosition");
        bronzeSnapshotId = PipelineDefinition.requireText(bronzeSnapshotId, "bronzeSnapshotId");
        authority = Objects.requireNonNull(authority, "authority");
        committedAt = Objects.requireNonNull(committedAt, "committedAt");
        if (authority == CheckpointAuthority.CALLER || authority == CheckpointAuthority.ORCHESTRATOR) {
            throw new IllegalArgumentException("checkpoint authority must be durable data evidence");
        }
    }
}
