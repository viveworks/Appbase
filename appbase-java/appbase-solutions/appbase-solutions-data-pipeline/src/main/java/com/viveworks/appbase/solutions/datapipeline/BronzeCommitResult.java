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

/** Durable bronze outcome and its coupled stage/checkpoint evidence.
 * @author Navaneeth Mysore G
 * @param disposition write outcome
 * @param stageReceipt committed or reconciled stage evidence
 * @param checkpointReceipt coupled source-progress evidence
 * @param quarantinedRow conflicting row retained for explicit resolution
 */
public record BronzeCommitResult(BronzeDisposition disposition,
                                 Optional<StageReceipt> stageReceipt,
                                 Optional<CheckpointReceipt> checkpointReceipt,
                                 Optional<PipelineRow> quarantinedRow)
{
    public BronzeCommitResult {
        disposition = Objects.requireNonNull(disposition, "disposition");
        stageReceipt = Objects.requireNonNull(stageReceipt, "stageReceipt");
        checkpointReceipt = Objects.requireNonNull(checkpointReceipt, "checkpointReceipt");
        quarantinedRow = Objects.requireNonNull(quarantinedRow, "quarantinedRow");
        final boolean conflict = disposition == BronzeDisposition.QUARANTINED_CONFLICT;
        if (conflict != quarantinedRow.isPresent() ||
                conflict == stageReceipt.isPresent() || conflict == checkpointReceipt.isPresent())
        {
            throw new IllegalArgumentException("conflicts require quarantine only; commits require both receipts");
        }
    }
}
