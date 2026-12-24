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

package com.viveworks.appbase.client.cloud.storage.dataplatform.internal;

import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryState;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Thread-safe truthful state transition gate.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class QueryStateMachine {
    private static final Map<QueryState, Set<QueryState>> ALLOWED = Map.of(
            QueryState.QUEUED, EnumSet.of(QueryState.RUNNING, QueryState.CANCEL_REQUESTED,
                    QueryState.SUCCEEDED, QueryState.FAILED, QueryState.CANCELLED,
                    QueryState.RESULT_EXPIRED, QueryState.OUTCOME_UNKNOWN),
            QueryState.RUNNING, EnumSet.of(QueryState.CANCEL_REQUESTED, QueryState.SUCCEEDED,
                    QueryState.FAILED, QueryState.CANCELLED, QueryState.RESULT_EXPIRED, QueryState.OUTCOME_UNKNOWN),
            QueryState.CANCEL_REQUESTED, EnumSet.of(QueryState.SUCCEEDED, QueryState.FAILED,
                    QueryState.CANCELLED, QueryState.RESULT_EXPIRED, QueryState.OUTCOME_UNKNOWN),
            QueryState.SUCCEEDED, EnumSet.of(QueryState.RESULT_EXPIRED),
            QueryState.OUTCOME_UNKNOWN, EnumSet.of(QueryState.SUCCEEDED, QueryState.FAILED,
                    QueryState.CANCELLED, QueryState.RESULT_EXPIRED));

    private QueryState state;

    public QueryStateMachine(final QueryState initial) {
        if (initial != QueryState.QUEUED && initial != QueryState.RUNNING) {
            throw new IllegalArgumentException("initial state must be QUEUED or RUNNING");
        }
        state = initial;
    }

    public synchronized QueryState getState() { return state; }

    /**
     * Advances to a permitted truthful lifecycle state.
     *
     * @param next requested state
     * @return the accepted state
     * @throws IllegalStateException when the transition is not permitted
     */
    public synchronized QueryState advance(final QueryState next) {
        if (next == null) { throw new IllegalArgumentException("next state is required"); }
        if (next == state) { return state; }
        if (!ALLOWED.getOrDefault(state, Set.of()).contains(next)) {
            throw new IllegalStateException("invalid query state transition: " + state + " -> " + next);
        }
        state = next;
        return state;
    }
}
