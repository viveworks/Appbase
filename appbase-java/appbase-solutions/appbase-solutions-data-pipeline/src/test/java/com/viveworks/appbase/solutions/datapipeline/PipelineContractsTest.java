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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PipelineContractsTest {
    private static final BackendCapabilities CAPABLE_BACKEND =
            new BackendCapabilities(true, false, false, true, true, true);

    @Test
    void test_AC3136_1_canonical_definition_is_order_independent_and_versioned() {
        final Map<String, Long> reversed = new LinkedHashMap<>();
        reversed.put("warehouse", 4L);
        reversed.put("lakehouse", 2L);
        final PipelineDefinition first = definition(1, "schema-a", reversed,
                CheckpointAuthority.TABLE_COMMIT_RECEIPT);
        final PipelineDefinition second = definition(1, "schema-a",
                Map.of("lakehouse", 2L, "warehouse", 4L),
                CheckpointAuthority.TABLE_COMMIT_RECEIPT);

        assertEquals(first.canonicalForm(), second.canonicalForm());
        assertNotEquals(first.canonicalForm(), definition(2, "schema-a", reversed,
                CheckpointAuthority.TABLE_COMMIT_RECEIPT).canonicalForm());
    }

    @Test
    void test_AC3136_2_same_identity_digest_deduplicates_changed_bytes_conflict() {
        final PipelineRow original = row("digest-a");
        assertEquals(PipelineRow.RetryDisposition.DEDUPLICATE,
                original.compareRetry(row("digest-a")));
        assertEquals(PipelineRow.RetryDisposition.CONFLICT,
                original.compareRetry(row("digest-b")));
    }

    @Test
    void test_AC3136_3_admission_rejects_unknown_semantics_and_weak_capabilities() {
        final PipelineDefinition current = definition(1, "schema-a", Map.of("lakehouse", 2L),
                CheckpointAuthority.TABLE_COMMIT_RECEIPT);
        assertFailure(AdmissionFailureCode.UNKNOWN_FIELD,
                request(current, Optional.empty(), CAPABLE_BACKEND,
                        Set.of("pipelineId", "surprise"), Set.of()));

        final PipelineDefinition changedAtSameVersion = definition(1, "schema-b",
                Map.of("lakehouse", 2L), CheckpointAuthority.TABLE_COMMIT_RECEIPT);
        assertFailure(AdmissionFailureCode.INCOMPATIBLE_SCHEMA,
                request(changedAtSameVersion, Optional.of(current), CAPABLE_BACKEND,
                        PipelineAdmission.KNOWN_CONFIGURATION_FIELDS, Set.of()));

        final BackendCapabilities weak = new BackendCapabilities(false, true, false, true, true, true);
        assertFailure(AdmissionFailureCode.MISSING_ATOMICITY,
                request(current, Optional.empty(), weak,
                        PipelineAdmission.KNOWN_CONFIGURATION_FIELDS, Set.of()));
    }

    @Test
    void test_AC3136_3_admission_rejects_generation_rollback_and_closed_dependencies() {
        final PipelineDefinition previous = definition(1, "schema-a", Map.of("lakehouse", 5L),
                CheckpointAuthority.TABLE_COMMIT_RECEIPT);
        final PipelineDefinition rollback = definition(2, "schema-a", Map.of("lakehouse", 4L),
                CheckpointAuthority.TABLE_COMMIT_RECEIPT);
        assertFailure(AdmissionFailureCode.GENERATION_ROLLBACK,
                request(rollback, Optional.of(previous), CAPABLE_BACKEND,
                        PipelineAdmission.KNOWN_CONFIGURATION_FIELDS, Set.of()));
        assertFailure(AdmissionFailureCode.FORBIDDEN_DEPENDENCY,
                request(previous, Optional.empty(), CAPABLE_BACKEND,
                        PipelineAdmission.KNOWN_CONFIGURATION_FIELDS,
                        Set.of("com.viveworks.appbase:appbase-paas:2.0.0")));
    }

    @Test
    void test_AC3136_4_pass_through_is_shipped_and_replaceable() {
        final PipelineRow row = row("digest-a");
        assertSame(row, DataPipelineTransform.passThrough().transform(
                PipelineStage.RAW, PipelineStage.BRONZE, row));
        final DataPipelineTransform replacement = (input, output, source) -> row("replacement");
        assertEquals("replacement", replacement.transform(
                PipelineStage.BRONZE, PipelineStage.SILVER, row).contentDigest());
    }

    @Test
    void test_AC3136_5_rejects_caller_checkpoint_authority_and_invalid_scd_interval() {
        final PipelineDefinition callerControlled = definition(1, "schema-a",
                Map.of("lakehouse", 1L), CheckpointAuthority.CALLER);
        assertFailure(AdmissionFailureCode.CALLER_CHECKPOINT_AUTHORITY,
                request(callerControlled, Optional.empty(), CAPABLE_BACKEND,
                        PipelineAdmission.KNOWN_CONFIGURATION_FIELDS, Set.of()));
        final Instant now = Instant.parse("2026-12-07T00:00:00Z");
        assertThrows(IllegalArgumentException.class, () -> new ScdCommand(
                "customer", "C-1", now, Optional.of(now), "event-1", Map.of(), false));
    }

    private static PipelineAdmissionRequest request(
            final PipelineDefinition definition,
            final Optional<PipelineDefinition> previous,
            final BackendCapabilities backend,
            final Set<String> fields,
            final Set<String> dependencies)
    {
        return new PipelineAdmissionRequest(definition, previous, backend, fields, dependencies);
    }

    private static void assertFailure(final AdmissionFailureCode code,
                                      final PipelineAdmissionRequest request)
    {
        final PipelineAdmissionException failure = assertThrows(
                PipelineAdmissionException.class, () -> PipelineAdmission.admit(request));
        assertEquals(code, failure.code());
    }

    private static PipelineDefinition definition(
            final int version,
            final String fingerprint,
            final Map<String, Long> generations,
            final CheckpointAuthority authority)
    {
        return new PipelineDefinition(version, "orders", "object-drop", 1, fingerprint,
                "orders-checkpoint",
                Map.of(PipelineStage.BRONZE, "bronze_orders",
                        PipelineStage.SILVER, "silver_orders",
                        PipelineStage.GOLD, "gold_orders"),
                Map.of(PipelineStage.BRONZE, "identity-v1",
                        PipelineStage.SILVER, "identity-v1",
                        PipelineStage.GOLD, "identity-v1"),
                "quality-v1", generations, authority,
                new OrchestrationPolicy("dagster", 3, true, true));
    }

    private static PipelineRow row(final String digest) {
        final Instant eventTime = Instant.parse("2026-12-07T00:00:00Z");
        return new PipelineRow("event-1", "partition-0", "offset-7", eventTime,
                eventTime, eventTime.plusSeconds(1), 1, Map.of("source", "fixture"),
                digest, Map.of("amount", 12));
    }
}
