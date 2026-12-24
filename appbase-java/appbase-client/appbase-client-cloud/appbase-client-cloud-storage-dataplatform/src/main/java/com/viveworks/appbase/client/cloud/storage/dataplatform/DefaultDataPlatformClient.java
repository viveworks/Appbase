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

import com.viveworks.appbase.client.cloud.storage.dataplatform.classification.StatementClassifier;
import com.viveworks.appbase.client.cloud.storage.dataplatform.exception.DataPlatformException;
import com.viveworks.appbase.client.cloud.storage.dataplatform.internal.PageContextValidator;
import com.viveworks.appbase.client.cloud.storage.dataplatform.internal.QueryStateMachine;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.CancellationReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformRow;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.PageRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryId;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryState;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryStatus;
import com.viveworks.appbase.client.cloud.storage.dataplatform.spi.DataPlatformDriver;
import com.viveworks.appbase.client.cloud.storage.dataplatform.telemetry.DataPlatformTelemetry;
import com.viveworks.appbase.client.cloud.storage.dataplatform.telemetry.DataPlatformTelemetryEvent;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeoutException;

/**
 * Default policy layer: classification and context checks always happen before driver calls;
 * remote errors are sanitized and cancellation never fabricates a terminal state.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class DefaultDataPlatformClient implements DataPlatformClient {
    private final DataPlatformDriver driver;
    private final StatementClassifier classifier;
    private final DataPlatformTelemetry telemetry;
    private final ConcurrentMap<QueryId, QueryContext> contexts = new ConcurrentHashMap<>();
    private final ConcurrentMap<QueryId, QueryStateMachine> states = new ConcurrentHashMap<>();

    public DefaultDataPlatformClient(
            final DataPlatformDriver driver,
            final StatementClassifier classifier,
            final DataPlatformTelemetry telemetry)
    {
        if (driver == null || classifier == null || telemetry == null) {
            throw new IllegalArgumentException("driver, classifier, and telemetry are required");
        }
        this.driver = driver;
        this.classifier = classifier;
        this.telemetry = telemetry;
    }

    @Override
    public Mono<QueryReceipt> submit(final QueryRequest request) {
        if (request == null) { return Mono.error(new IllegalArgumentException("request is required")); }
        return Mono.defer(() -> {
            classifier.classify(request.sql());
            Mono<QueryReceipt> submission = driver.submit(request);
            if (request.deadline().isPresent()) {
                submission = submission.timeout(request.deadline().get());
            }
            return submission
                    .doOnNext(receipt -> remember(request, receipt))
                    .doOnNext(receipt -> emit("submit", Optional.of(receipt.queryId()),
                            Optional.of(receipt.state()), Optional.empty()))
                    .onErrorMap(this::sanitize);
        });
    }

    @Override
    public Flux<DataPlatformRow> rows(final QueryId queryId, final PageRequest pageRequest) {
        if (queryId == null || pageRequest == null) {
            return Flux.error(new IllegalArgumentException("queryId and pageRequest are required"));
        }
        return Flux.defer(() -> {
            final QueryContext context = contexts.get(queryId);
            if (context == null) {
                return Flux.error(new DataPlatformException(
                        DataPlatformException.Code.PAGINATION_CONTEXT, Optional.of(queryId)));
            }
            PageContextValidator.requireValid(queryId, context.principalId, context.configurationId, pageRequest);
            return driver.rows(queryId, pageRequest)
                    .doOnCancel(() -> requestCancellation(queryId))
                    .onErrorMap(this::sanitize);
        });
    }

    @Override
    public Mono<QueryStatus> status(final QueryId queryId) {
        if (queryId == null) { return Mono.error(new IllegalArgumentException("queryId is required")); }
        return driver.status(queryId)
                .doOnNext(status -> applyRemoteState(status.queryId(), status.state()))
                .doOnNext(status -> emit("status", Optional.of(queryId), Optional.of(status.state()), status.errorCode()))
                .onErrorMap(this::sanitize);
    }

    @Override
    public Mono<CancellationReceipt> cancel(final QueryId queryId) {
        if (queryId == null) { return Mono.error(new IllegalArgumentException("queryId is required")); }
        return Mono.defer(() -> {
            markCancelRequested(queryId);
            return driver.cancel(queryId)
                    .doOnNext(receipt -> applyRemoteState(receipt.queryId(), receipt.state()))
                    .doOnNext(receipt -> emit("cancel", Optional.of(queryId),
                            Optional.of(receipt.state()), Optional.empty()))
                    .onErrorMap(this::sanitize);
        });
    }

    private void remember(final QueryRequest request, final QueryReceipt receipt) {
        contexts.put(receipt.queryId(), new QueryContext(request.principalId(), request.configurationId()));
        states.put(receipt.queryId(), new QueryStateMachine(receipt.state()));
    }

    private void requestCancellation(final QueryId queryId) {
        markCancelRequested(queryId);
        driver.cancel(queryId).subscribe(
                receipt -> safelyApplyRemoteState(receipt.queryId(), receipt.state()),
                ignored -> safelyApplyRemoteState(queryId, QueryState.OUTCOME_UNKNOWN));
    }

    private void markCancelRequested(final QueryId queryId) {
        final QueryStateMachine state = states.get(queryId);
        if (state != null && (state.getState() == QueryState.QUEUED || state.getState() == QueryState.RUNNING)) {
            state.advance(QueryState.CANCEL_REQUESTED);
        }
    }

    private void applyRemoteState(final QueryId queryId, final QueryState remoteState) {
        final QueryStateMachine state = states.get(queryId);
        if (state == null || remoteState == QueryState.QUEUED || remoteState == QueryState.RUNNING ||
                remoteState == QueryState.CANCEL_REQUESTED && state.getState() == QueryState.CANCEL_REQUESTED)
        {
            return;
        }
        state.advance(remoteState);
    }

    private void safelyApplyRemoteState(final QueryId queryId, final QueryState remoteState) {
        try {
            applyRemoteState(queryId, remoteState);
        } catch (final IllegalStateException ignored) {
            // A terminal state observed before this asynchronous cancellation result remains authoritative.
        }
    }

    private RuntimeException sanitize(final Throwable failure) {
        if (failure instanceof DataPlatformException) {
            return (DataPlatformException) failure;
        }
        final DataPlatformException.Code code = failure instanceof TimeoutException ?
                DataPlatformException.Code.OUTCOME_UNKNOWN : DataPlatformException.Code.REMOTE_FAILURE;
        emit("failure", Optional.empty(), Optional.empty(), Optional.of(code.name()));
        return new DataPlatformException(code, Optional.empty());
    }

    private void emit(
            final String operation,
            final Optional<QueryId> queryId,
            final Optional<QueryState> state,
            final Optional<String> errorCode)
    {
        try {
            telemetry.emit(new DataPlatformTelemetryEvent(operation, queryId, state, errorCode));
        } catch (final RuntimeException ignored) {
            // Observability must not change query semantics.
        }
    }

    private record QueryContext(String principalId, String configurationId) { }
}
