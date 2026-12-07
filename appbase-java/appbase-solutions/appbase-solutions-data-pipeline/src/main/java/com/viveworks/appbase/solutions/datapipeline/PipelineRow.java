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
import java.util.Map;
import java.util.Objects;

/** Provider-neutral row identity and provenance carried through every stage.
 * @author Navaneeth Mysore G
 * @param eventId stable source event identity
 * @param sourcePartition source partition or object namespace
 * @param sourcePosition source offset or object revision
 * @param eventTime event observation time
 * @param effectiveTime business-effective time
 * @param ingestionTime pipeline ingestion time
 * @param schemaVersion payload schema version
 * @param provenance immutable source provenance
 * @param contentDigest payload digest
 * @param value provider-neutral payload
 */
public record PipelineRow(
        String eventId,
        String sourcePartition,
        String sourcePosition,
        Instant eventTime,
        Instant effectiveTime,
        Instant ingestionTime,
        int schemaVersion,
        Map<String, String> provenance,
        String contentDigest,
        Map<String, Object> value)
{

    public PipelineRow {
        eventId = PipelineDefinition.requireText(eventId, "eventId");
        sourcePartition = PipelineDefinition.requireText(sourcePartition, "sourcePartition");
        sourcePosition = PipelineDefinition.requireText(sourcePosition, "sourcePosition");
        eventTime = Objects.requireNonNull(eventTime, "eventTime");
        effectiveTime = Objects.requireNonNull(effectiveTime, "effectiveTime");
        ingestionTime = Objects.requireNonNull(ingestionTime, "ingestionTime");
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
        provenance = Map.copyOf(Objects.requireNonNull(provenance, "provenance"));
        contentDigest = PipelineDefinition.requireText(contentDigest, "contentDigest");
        value = Map.copyOf(Objects.requireNonNull(value, "value"));
    }

    /**
     * Compares a retry candidate using stable source identity and content digest.
     * @param candidate retry candidate
     * @return distinct, deduplicate, or conflict
     */
    public RetryDisposition compareRetry(final PipelineRow candidate) {
        Objects.requireNonNull(candidate, "candidate");
        if (!eventId.equals(candidate.eventId) || !sourcePartition.equals(candidate.sourcePartition) ||
                !sourcePosition.equals(candidate.sourcePosition))
        {
            return RetryDisposition.DISTINCT;
        }
        return contentDigest.equals(candidate.contentDigest) ?
                RetryDisposition.DEDUPLICATE : RetryDisposition.CONFLICT;
    }

    /** Result of comparing a candidate row with an already observed identity. */
    public enum RetryDisposition {
        DISTINCT,
        DEDUPLICATE,
        CONFLICT
    }
}
