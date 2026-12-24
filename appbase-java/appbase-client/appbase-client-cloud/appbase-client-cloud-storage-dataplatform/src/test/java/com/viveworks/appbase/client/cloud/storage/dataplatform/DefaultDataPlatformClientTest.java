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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.Optional;

/** Dogfoods the reusable contract against the provider-free fake. */
public final class DefaultDataPlatformClientTest extends DataPlatformClientContractTest {
    @Override
    protected DataPlatformClientContractHarness harness() {
        final InMemoryDataPlatformDriver driver = new InMemoryDataPlatformDriver();
        return new DataPlatformClientContractHarness() {
            @Override public DataPlatformDriver driver() { return driver; }
            @Override public QueryRequest selectRequest() {
                return new QueryRequest("SELECT value FROM dataset", QueryParameters.none(),
                        "principal", "configuration", Optional.empty());
            }
            @Override public QueryRequest withSelectRequest() {
                return new QueryRequest("WITH x AS (SELECT 1) SELECT * FROM x", QueryParameters.none(),
                        "principal", "configuration", Optional.empty());
            }
            @Override public PageRequest pageRequest() {
                return new PageRequest(3, Optional.empty(), "principal", "configuration");
            }
        };
    }

    @Test
    void test_AC3405_2_deadlineTimeoutIsSanitizedAsOutcomeUnknown() {
        final DefaultDataPlatformClient client = new DefaultDataPlatformClient(
                new SubmitOnlyDriver(Mono.never()), new DefaultStatementClassifier(), event -> { });
        final QueryRequest request = new QueryRequest(
                "SELECT 1", QueryParameters.none(), "principal", "configuration", Optional.of(Duration.ofSeconds(1)));

        StepVerifier.withVirtualTime(() -> client.submit(request))
                .thenAwait(Duration.ofSeconds(2))
                .expectErrorMatches(error -> error instanceof DataPlatformException &&
                        ((DataPlatformException) error).getCode() == DataPlatformException.Code.OUTCOME_UNKNOWN &&
                        !error.getMessage().contains("SELECT"))
                .verify();
    }

    @Test
    void test_AC3405_2_providerErrorTextIsNotPropagated() {
        final DefaultDataPlatformClient client = new DefaultDataPlatformClient(
                new SubmitOnlyDriver(Mono.error(new IllegalStateException("provider secret and raw SQL"))),
                new DefaultStatementClassifier(), event -> { });
        final QueryRequest request = new QueryRequest(
                "SELECT secret FROM private", QueryParameters.none(), "principal", "configuration", Optional.empty());

        StepVerifier.create(client.submit(request))
                .expectErrorMatches(error -> error instanceof DataPlatformException &&
                        error.getMessage().equals("REMOTE_FAILURE"))
                .verify();
    }

    @Test
    void test_AC3405_2_telemetryFailureCannotChangeQuerySemantics() {
        final InMemoryDataPlatformDriver driver = new InMemoryDataPlatformDriver();
        final DefaultDataPlatformClient client = new DefaultDataPlatformClient(
                driver, new DefaultStatementClassifier(), event -> { throw new IllegalStateException("sink down"); });
        final QueryRequest request = new QueryRequest(
                "SELECT 1", QueryParameters.none(), "principal", "configuration", Optional.empty());
        Assertions.assertNotNull(client.submit(request).block(Duration.ofSeconds(1)));
    }

    @Test
    void test_AC3405_2_localCancelDoesNotFabricateCancelledState() {
        final InMemoryDataPlatformDriver driver = new InMemoryDataPlatformDriver();
        final DefaultDataPlatformClient client = new DefaultDataPlatformClient(
                driver, new DefaultStatementClassifier(), event -> { });
        final QueryRequest request = new QueryRequest(
                "SELECT 1", QueryParameters.none(), "principal", "configuration", Optional.empty());
        final QueryReceipt receipt = client.submit(request).block(Duration.ofSeconds(1));
        Assertions.assertNotNull(receipt);
        Assertions.assertEquals(QueryState.RUNNING,
                client.cancel(receipt.queryId()).block(Duration.ofSeconds(1)).state());
    }

    @Test
    void test_AC3405_2_lateTerminalStatusResolvesUnknownOutcome() {
        final InMemoryDataPlatformDriver driver = new InMemoryDataPlatformDriver();
        final DefaultDataPlatformClient client = new DefaultDataPlatformClient(
                driver, new DefaultStatementClassifier(), event -> { });
        final QueryRequest request = new QueryRequest(
                "SELECT 1", QueryParameters.none(), "principal", "configuration", Optional.empty());
        final QueryReceipt receipt = client.submit(request).block(Duration.ofSeconds(1));
        Assertions.assertNotNull(receipt);
        driver.setState(QueryState.OUTCOME_UNKNOWN);
        Assertions.assertEquals(QueryState.OUTCOME_UNKNOWN,
                client.status(receipt.queryId()).block(Duration.ofSeconds(1)).state());
        driver.setState(QueryState.SUCCEEDED);
        Assertions.assertEquals(QueryState.SUCCEEDED,
                client.status(receipt.queryId()).block(Duration.ofSeconds(1)).state());
    }

    private static final class SubmitOnlyDriver implements DataPlatformDriver {
        private final Mono<QueryReceipt> submission;

        private SubmitOnlyDriver(final Mono<QueryReceipt> submission) { this.submission = submission; }
        @Override public Mono<QueryReceipt> submit(final QueryRequest request) { return submission; }
        @Override public Flux<DataPlatformRow> rows(final QueryId queryId, final PageRequest request) {
            return Flux.error(new UnsupportedOperationException());
        }
        @Override public Mono<QueryStatus> status(final QueryId queryId) {
            return Mono.error(new UnsupportedOperationException());
        }
        @Override public Mono<CancellationReceipt> cancel(final QueryId queryId) {
            return Mono.error(new UnsupportedOperationException());
        }
    }
}
