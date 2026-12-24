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

import com.viveworks.appbase.client.cloud.storage.dataplatform.model.CancellationReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformColumn;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformRow;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformSchema;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformValue;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.PageRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryId;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryState;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryStatus;
import com.viveworks.appbase.client.cloud.storage.dataplatform.spi.DataPlatformDriver;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic provider-free contract fake; never live-provider evidence. */
public final class InMemoryDataPlatformDriver implements DataPlatformDriver {
    private final AtomicInteger submitCalls = new AtomicInteger();
    private final AtomicInteger rowCalls = new AtomicInteger();
    private final AtomicInteger cancelCalls = new AtomicInteger();
    private final QueryId queryId = new QueryId("query-1");
    private volatile QueryState state = QueryState.RUNNING;
    private volatile QueryRequest lastRequest;

    @Override
    public Mono<QueryReceipt> submit(final QueryRequest request) {
        lastRequest = request;
        submitCalls.incrementAndGet();
        return Mono.just(new QueryReceipt(queryId, QueryState.RUNNING));
    }

    @Override
    public Flux<DataPlatformRow> rows(final QueryId requestedId, final PageRequest pageRequest) {
        rowCalls.incrementAndGet();
        final DataPlatformSchema schema = new DataPlatformSchema(List.of(
                new DataPlatformColumn("value", "SIGNED_INTEGER", false)));
        return Flux.range(1, pageRequest.pageSize())
                .map(value -> new DataPlatformRow(schema, List.of(new DataPlatformValue.IntegerValue(value))));
    }

    @Override
    public Mono<QueryStatus> status(final QueryId requestedId) {
        return Mono.just(new QueryStatus(requestedId, state, Optional.empty()));
    }

    @Override
    public Mono<CancellationReceipt> cancel(final QueryId requestedId) {
        cancelCalls.incrementAndGet();
        return Mono.just(new CancellationReceipt(requestedId, true, state));
    }

    public int getSubmitCalls() { return submitCalls.get(); }
    public int getRowCalls() { return rowCalls.get(); }
    public int getCancelCalls() { return cancelCalls.get(); }
    public QueryRequest getLastRequest() { return lastRequest; }
    public QueryId getQueryId() { return queryId; }
    public void setState(final QueryState state) { this.state = state; }
}
