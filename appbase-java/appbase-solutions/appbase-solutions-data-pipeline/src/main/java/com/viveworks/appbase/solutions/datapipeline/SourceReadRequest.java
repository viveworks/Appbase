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

/** Bounded source read request without caller-controlled checkpoint or destination identity.
 * @author Navaneeth Mysore G
 * @param runId stable run attempt identity
 * @param priorCheckpoint last data-authoritative checkpoint, when present
 * @param maxRecords maximum records returned in one batch
 */
public record SourceReadRequest(String runId, Optional<CheckpointReceipt> priorCheckpoint,
                                int maxRecords)
{
    public SourceReadRequest {
        runId = PipelineDefinition.requireText(runId, "runId");
        priorCheckpoint = Objects.requireNonNull(priorCheckpoint, "priorCheckpoint");
        if (maxRecords < 1) {
            throw new IllegalArgumentException("maxRecords must be positive");
        }
    }
}
