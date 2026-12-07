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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class BronzeIngestionTest {
    private static final BackendCapabilities CAPABLE =
            new BackendCapabilities(true, false, false, true, true, true);

    @Test
    void test_AC3738_1_object_and_table_leaves_are_configuration_selectable() {
        final PipelineRow row = row("event-1", "offset-1", 1, "digest-a");
        final SourceConnector object = new ObjectStorageSourceConnector(
                "object-drop", request -> batch("object-lease", row));
        final SourceConnector table = new TableSnapshotSourceConnector(
                "table-snapshot", request -> batch("table-lease", row));
        final SourceConnectorRegistry registry = new SourceConnectorRegistry(List.of(object, table));

        assertSame(object, registry.select("object-drop"));
        assertSame(table, registry.select("table-snapshot"));
        assertThrows(IllegalArgumentException.class, () -> registry.select("missing"));
    }

    @Test
    void test_AC3738_2_replay_rebalance_and_replacement_are_deterministic() {
        final AtomicBronzeStore store = new AtomicBronzeStore();
        final PipelineRow original = row("event-1", "offset-1", 1, "digest-a");
        final PipelineRow replacement = row("event-1", "offset-1", 1, "digest-b");

        final BronzeCommitResult first = ingest(original, "lease-a", store).get(0);
        final BronzeCommitResult replay = ingest(original, "lease-b", store).get(0);
        final BronzeCommitResult conflict = ingest(replacement, "lease-c", store).get(0);

        assertEquals(BronzeDisposition.COMMITTED, first.disposition());
        assertEquals(BronzeDisposition.DEDUPLICATED, replay.disposition());
        assertEquals(first.stageReceipt(), replay.stageReceipt());
        assertEquals(first.checkpointReceipt(), replay.checkpointReceipt());
        assertEquals(BronzeDisposition.QUARANTINED_CONFLICT, conflict.disposition());
        assertEquals(Optional.of(replacement), conflict.quarantinedRow());
        assertFalse(conflict.checkpointReceipt().isPresent());
        assertEquals(1, store.committedRows());
    }

    @Test
    void test_AC3738_3_lost_ack_and_restart_reconcile_without_duplicate() {
        final AtomicBronzeStore durable = new AtomicBronzeStore();
        final AtomicBoolean loseAcknowledgement = new AtomicBoolean(true);
        final BronzeStore lossy = new BronzeStore() {
            @Override
            public BackendCapabilities capabilities() {
                return durable.capabilities();
            }

            @Override
            public BronzeCommitResult commit(final BronzeCommitCommand command) {
                final BronzeCommitResult result = durable.commit(command);
                if (loseAcknowledgement.getAndSet(false)) {
                    throw new IllegalStateException("acknowledgement lost after durable commit");
                }
                return result;
            }
        };
        final PipelineRow row = row("event-1", "offset-1", 1, "digest-a");

        assertThrows(IllegalStateException.class, () -> ingest(row, "lease-a", lossy));
        final BronzeCommitResult restarted = ingest(row, "lease-b", durable).get(0);

        assertEquals(BronzeDisposition.DEDUPLICATED, restarted.disposition());
        assertEquals(1, durable.committedRows());
        assertEquals("orders-checkpoint", restarted.checkpointReceipt().orElseThrow().namespace());
    }

    @Test
    void test_AC3738_4_partial_failure_and_cancellation_do_not_advance_uncommitted_rows() {
        final AtomicBronzeStore durable = new AtomicBronzeStore();
        final AtomicInteger calls = new AtomicInteger();
        final BronzeStore failSecond = new BronzeStore() {
            @Override
            public BackendCapabilities capabilities() {
                return durable.capabilities();
            }

            @Override
            public BronzeCommitResult commit(final BronzeCommitCommand command) {
                if (calls.incrementAndGet() == 2) {
                    throw new IllegalStateException("partial failure");
                }
                return durable.commit(command);
            }
        };
        final SourceConnector twoRows = new ObjectStorageSourceConnector("object-drop", request ->
                new SourceBatch("lease-a", List.of(
                        row("event-1", "offset-1", 1, "digest-a"),
                        row("event-2", "offset-2", 1, "digest-b")), true));

        assertThrows(IllegalStateException.class, () -> BronzeIngestion.ingest(
                definition(), twoRows, request(), DataPipelineTransform.passThrough(), failSecond));
        assertEquals(1, durable.committedRows());

        final SourceConnector cancelled = new ObjectStorageSourceConnector("object-drop", request -> {
            throw new CancellationException("cancelled before batch publication");
        });
        assertThrows(CancellationException.class, () -> BronzeIngestion.ingest(
                definition(), cancelled, request(), DataPipelineTransform.passThrough(), durable));
        assertEquals(1, durable.committedRows());
    }

    @Test
    void test_AC3738_5_readiness_schema_and_identity_fail_closed_before_commit() {
        final AtomicBoolean read = new AtomicBoolean();
        final SourceConnector connector = new ObjectStorageSourceConnector("object-drop", request -> {
            read.set(true);
            return batch("lease-a", row("event-1", "offset-1", 1, "digest-a"));
        });
        final BronzeStore weak = new AtomicBronzeStore(
                new BackendCapabilities(false, true, false, true, true, true));
        final PipelineAdmissionException readiness = assertThrows(PipelineAdmissionException.class,
                () -> BronzeIngestion.ingest(definition(), connector, request(),
                        DataPipelineTransform.passThrough(), weak));
        assertEquals(AdmissionFailureCode.MISSING_ATOMICITY, readiness.code());
        assertFalse(read.get());

        final AtomicBronzeStore durable = new AtomicBronzeStore();
        assertThrows(IllegalArgumentException.class,
                () -> ingest(row("event-1", "offset-1", 2, "digest-a"), "lease-a", durable));
        assertThrows(IllegalArgumentException.class, () -> BronzeIngestion.ingest(
                definition(), connector, request(), (input, output, source) ->
                        row("different-event", source.sourcePosition(), 1, source.contentDigest()), durable));
        assertEquals(0, durable.committedRows());
    }

    private static List<BronzeCommitResult> ingest(final PipelineRow row, final String lease,
                                                   final BronzeStore store)
    {
        final SourceConnector connector = new ObjectStorageSourceConnector(
                "object-drop", request -> batch(lease, row));
        return BronzeIngestion.ingest(definition(), connector, request(),
                DataPipelineTransform.passThrough(), store);
    }

    private static SourceBatch batch(final String lease, final PipelineRow row) {
        return new SourceBatch(lease, List.of(row), true);
    }

    private static SourceReadRequest request() {
        return new SourceReadRequest("run-1", Optional.empty(), 100);
    }

    private static PipelineDefinition definition() {
        return new PipelineDefinition(1, "orders", "object-drop", 1, "schema-a",
                "orders-checkpoint",
                Map.of(PipelineStage.BRONZE, "bronze_orders",
                        PipelineStage.SILVER, "silver_orders",
                        PipelineStage.GOLD, "gold_orders"),
                Map.of(PipelineStage.BRONZE, "identity-v1",
                        PipelineStage.SILVER, "silver-v1",
                        PipelineStage.GOLD, "gold-v1"),
                "quality-v1", Map.of("lakehouse", 1L),
                CheckpointAuthority.TABLE_COMMIT_RECEIPT,
                new OrchestrationPolicy("dagster", 3, true, true));
    }

    private static PipelineRow row(final String eventId, final String position,
                                   final int schemaVersion, final String digest)
    {
        final Instant eventTime = Instant.parse("2026-12-07T00:00:00Z");
        return new PipelineRow(eventId, "partition-0", position, eventTime, eventTime,
                eventTime.plusSeconds(1), schemaVersion, Map.of("source", "fixture"),
                digest, Map.of("amount", 12));
    }

    private static final class AtomicBronzeStore implements BronzeStore {
        private final BackendCapabilities capabilities;
        private final Map<String, StoredCommit> rows = new LinkedHashMap<>();
        private final List<PipelineRow> quarantine = new ArrayList<>();

        private AtomicBronzeStore() {
            this(CAPABLE);
        }

        private AtomicBronzeStore(final BackendCapabilities capabilities) {
            this.capabilities = capabilities;
        }

        @Override
        public BackendCapabilities capabilities() {
            return capabilities;
        }

        @Override
        public BronzeCommitResult commit(final BronzeCommitCommand command) {
            final PipelineRow candidate = command.row();
            final String key = candidate.eventId() + "\u0000" + candidate.sourcePartition() +
                    "\u0000" + candidate.sourcePosition();
            final StoredCommit stored = rows.get(key);
            if (stored != null) {
                if (stored.row().compareRetry(candidate) == PipelineRow.RetryDisposition.DEDUPLICATE) {
                    return new BronzeCommitResult(BronzeDisposition.DEDUPLICATED,
                            Optional.of(stored.stage()), Optional.of(stored.checkpoint()),
                            Optional.empty());
                }
                quarantine.add(candidate);
                return new BronzeCommitResult(BronzeDisposition.QUARANTINED_CONFLICT,
                        Optional.empty(), Optional.empty(), Optional.of(candidate));
            }
            final String snapshot = "bronze-" + (rows.size() + 1);
            final Instant committedAt = Instant.parse("2026-12-07T01:00:00Z").plusSeconds(rows.size());
            final StageReceipt stage = new StageReceipt(command.pipelineId(), PipelineStage.BRONZE,
                    command.runId(), "raw:" + candidate.eventId(), snapshot,
                    command.transformFingerprint(), "not-applicable", 1, 0,
                    candidate.contentDigest(), committedAt);
            final CheckpointReceipt checkpoint = new CheckpointReceipt(
                    command.checkpointNamespace(), candidate.sourcePartition(),
                    candidate.sourcePosition(), snapshot,
                    CheckpointAuthority.TABLE_COMMIT_RECEIPT, committedAt);
            rows.put(key, new StoredCommit(candidate, stage, checkpoint));
            return new BronzeCommitResult(BronzeDisposition.COMMITTED, Optional.of(stage),
                    Optional.of(checkpoint), Optional.empty());
        }

        private int committedRows() {
            return rows.size();
        }
    }

    private record StoredCommit(PipelineRow row, StageReceipt stage,
                                CheckpointReceipt checkpoint) {
    }
}
