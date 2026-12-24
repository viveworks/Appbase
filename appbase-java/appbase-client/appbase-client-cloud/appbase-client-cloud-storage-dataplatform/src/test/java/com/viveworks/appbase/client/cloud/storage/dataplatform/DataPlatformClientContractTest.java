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
package com.viveworks.appbase.client.cloud.storage.dataplatform;

import com.viveworks.appbase.client.cloud.storage.dataplatform.classification.DefaultStatementClassifier;
import com.viveworks.appbase.client.cloud.storage.dataplatform.exception.DataPlatformException;
import com.viveworks.appbase.client.cloud.storage.dataplatform.exception.StatementRejectedException;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.CancellationReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformRow;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.PageRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryId;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryParameters;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryState;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryStatus;
import com.viveworks.appbase.client.cloud.storage.dataplatform.spi.DataPlatformDriver;
import com.viveworks.appbase.client.cloud.storage.dataplatform.telemetry.DataPlatformTelemetry;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/** Reusable provider contract; each N02/N03 leaf must extend this against its real driver. */
public abstract class DataPlatformClientContractTest {
    protected abstract DataPlatformClientContractHarness harness();

    private static QueryRequest request(final String sql) {
        return new QueryRequest(sql, QueryParameters.none(), "principal", "configuration", Optional.empty());
    }

    private static DefaultDataPlatformClient client(final DataPlatformDriver driver) {
        return new DefaultDataPlatformClient(driver, new DefaultStatementClassifier(), DataPlatformTelemetry.NONE);
    }

    @Test
    void test_AC3405_1_explicitReadOnlySurfaceSubmitsSelectWithoutChangingSql() {
        final DataPlatformClientContractHarness harness = harness();
        final TrackingDriver driver = new TrackingDriver(harness.driver());
        StepVerifier.create(client(driver).submit(harness.selectRequest()))
                .expectNextMatches(receipt -> receipt.state() == QueryState.QUEUED ||
                        receipt.state() == QueryState.RUNNING)
                .verifyComplete();
        Assertions.assertEquals(1, driver.getSubmitCalls());
        Assertions.assertEquals(harness.selectRequest().sql(), driver.getLastRequest().sql());
    }

    @Test
    void test_AC3405_2_rejectedStatementsNeverInvokeProvider() {
        final TrackingDriver driver = new TrackingDriver(harness().driver());
        final DefaultDataPlatformClient client = client(driver);
        for (final String sql : new String[]{
                "INSERT INTO t VALUES (1)", "CREATE TABLE t (id INT)", "SELECT 1; SELECT 2",
                "SHOW TABLES", "DESCRIBE t", "EXPLAIN SELECT 1", "CALL p()", "SE/**/LECT 1",
                "VACUUM t"})
        {
            StepVerifier.create(client.submit(request(sql)))
                    .expectError(StatementRejectedException.class)
                    .verify();
        }
        Assertions.assertEquals(0, driver.getSubmitCalls());
    }

    @Test
    void test_AC3405_2_rowsRespectDemandAndCancellationRequestsRemoteCancel() {
        final DataPlatformClientContractHarness harness = harness();
        final TrackingDriver driver = new TrackingDriver(harness.driver());
        final DefaultDataPlatformClient client = client(driver);
        final QueryReceipt receipt = client.submit(harness.selectRequest()).block(Duration.ofSeconds(1));
        Assertions.assertNotNull(receipt);

        StepVerifier.create(client.rows(receipt.queryId(), harness.pageRequest()), 0)
                .thenRequest(1)
                .expectNextCount(1)
                .thenCancel()
                .verify();

        Assertions.assertEquals(1, driver.getRowCalls());
        Assertions.assertEquals(1, driver.getCancelCalls());
    }

    @Test
    void test_AC3405_2_paginationContextMismatchFailsBeforeProvider() {
        final DataPlatformClientContractHarness harness = harness();
        final TrackingDriver driver = new TrackingDriver(harness.driver());
        final DefaultDataPlatformClient client = client(driver);
        final QueryReceipt receipt = client.submit(harness.selectRequest()).block(Duration.ofSeconds(1));
        Assertions.assertNotNull(receipt);

        StepVerifier.create(client.rows(receipt.queryId(),
                        new PageRequest(1, Optional.empty(), "foreign-principal",
                                harness.pageRequest().configurationId())))
                .expectErrorMatches(error -> error instanceof DataPlatformException &&
                        ((DataPlatformException) error).getCode() == DataPlatformException.Code.PAGINATION_CONTEXT)
                .verify();
        Assertions.assertEquals(0, driver.getRowCalls());
    }

    @Test
    void test_AC3405_2_cancelRequestDoesNotFabricateRemoteCancelled() {
        final DataPlatformClientContractHarness harness = harness();
        final TrackingDriver driver = new TrackingDriver(harness.driver());
        final DefaultDataPlatformClient client = client(driver);
        final QueryReceipt receipt = client.submit(harness.withSelectRequest())
                .block(Duration.ofSeconds(1));
        Assertions.assertNotNull(receipt);

        StepVerifier.create(client.cancel(receipt.queryId()))
                .expectNextMatches(cancel -> cancel.queryId().equals(receipt.queryId()) && cancel.state() != null)
                .verifyComplete();
        Assertions.assertEquals(1, driver.getCancelCalls());
    }

    private static final class TrackingDriver implements DataPlatformDriver {
        private final DataPlatformDriver delegate;
        private final AtomicInteger submitCalls = new AtomicInteger();
        private final AtomicInteger rowCalls = new AtomicInteger();
        private final AtomicInteger cancelCalls = new AtomicInteger();
        private volatile QueryRequest lastRequest;

        private TrackingDriver(final DataPlatformDriver delegate) { this.delegate = delegate; }
        @Override public Mono<QueryReceipt> submit(final QueryRequest value) {
            lastRequest = value;
            submitCalls.incrementAndGet();
            return delegate.submit(value);
        }
        @Override public Flux<DataPlatformRow> rows(final QueryId queryId, final PageRequest pageRequest) {
            rowCalls.incrementAndGet();
            return delegate.rows(queryId, pageRequest);
        }
        @Override public Mono<QueryStatus> status(final QueryId queryId) {
            return delegate.status(queryId);
        }
        @Override public Mono<CancellationReceipt> cancel(final QueryId queryId) {
            cancelCalls.incrementAndGet();
            return delegate.cancel(queryId);
        }
        int getSubmitCalls() { return submitCalls.get(); }
        int getRowCalls() { return rowCalls.get(); }
        int getCancelCalls() { return cancelCalls.get(); }
        QueryRequest getLastRequest() { return lastRequest; }
    }
}
