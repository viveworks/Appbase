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

/** Transaction and replay guarantees exposed by a selected destination provider.
 * @author Navaneeth Mysore G
 * @param atomicStagePublish atomic stage publication support
 * @param stagedWrite staged-write support
 * @param commitReconciliation durable commit reconciliation support
 * @param checkpointCommitCoupling checkpoint and write coupling support
 * @param idempotentReplay idempotent replay support
 * @param atomicScdCompareAndSwap atomic SCD compare-and-swap support
 */
public record BackendCapabilities(boolean atomicStagePublish, boolean stagedWrite,
                                  boolean commitReconciliation, boolean checkpointCommitCoupling,
                                  boolean idempotentReplay, boolean atomicScdCompareAndSwap)
{
    public boolean supportsStageCommit() {
        return atomicStagePublish || stagedWrite && commitReconciliation;
    }

    public boolean supportsRequiredPipelineSemantics() {
        return supportsStageCommit() && checkpointCommitCoupling && idempotentReplay;
    }

    /** Returns whether this backend can atomically close and insert SCD rows.
     * @return true when all SCD Type-2 guarantees are available
     */
    public boolean supportsScdType2() {
        return supportsRequiredPipelineSemantics() && atomicScdCompareAndSwap;
    }
}
