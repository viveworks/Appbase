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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** AC-first lifecycle transition proof. */
public final class QueryStateMachineTest {
    @Test
    void test_AC3405_2_allTruthfulLifecyclePathsRemainAvailable() {
        final QueryStateMachine success = new QueryStateMachine(QueryState.QUEUED);
        Assertions.assertEquals(QueryState.RUNNING, success.advance(QueryState.RUNNING));
        Assertions.assertEquals(QueryState.CANCEL_REQUESTED, success.advance(QueryState.CANCEL_REQUESTED));
        Assertions.assertEquals(QueryState.SUCCEEDED, success.advance(QueryState.SUCCEEDED));
        Assertions.assertEquals(QueryState.RESULT_EXPIRED, success.advance(QueryState.RESULT_EXPIRED));

        final QueryStateMachine late = new QueryStateMachine(QueryState.RUNNING);
        late.advance(QueryState.OUTCOME_UNKNOWN);
        Assertions.assertEquals(QueryState.FAILED, late.advance(QueryState.FAILED));

        final QueryStateMachine cancelled = new QueryStateMachine(QueryState.QUEUED);
        Assertions.assertEquals(QueryState.CANCELLED, cancelled.advance(QueryState.CANCELLED));
    }

    @Test
    void test_AC3405_2_terminalRegressionIsRejected() {
        final QueryStateMachine state = new QueryStateMachine(QueryState.RUNNING);
        state.advance(QueryState.SUCCEEDED);
        Assertions.assertEquals(QueryState.SUCCEEDED, state.advance(QueryState.SUCCEEDED));
        Assertions.assertThrows(IllegalStateException.class, () -> state.advance(QueryState.RUNNING));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new QueryStateMachine(QueryState.FAILED));
        Assertions.assertThrows(IllegalArgumentException.class, () -> state.advance(null));
    }
}
