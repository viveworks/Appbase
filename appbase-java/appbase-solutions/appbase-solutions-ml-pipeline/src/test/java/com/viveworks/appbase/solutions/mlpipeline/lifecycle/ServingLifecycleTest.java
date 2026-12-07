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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class ServingLifecycleTest {

    @Test
    void test_AC3816_06_candidate_follows_explicit_transitions() {
        assertEquals(ServingState.READY,
                ServingTransitions.requireTransition(ServingState.LOADING, ServingState.READY));
        assertEquals(ServingState.DRAINING,
                ServingTransitions.requireTransition(ServingState.READY, ServingState.DRAINING));
        assertEquals(ServingState.FAILED,
                ServingTransitions.requireTransition(ServingState.LOADING, ServingState.FAILED));
    }

    @Test
    void test_AC3816_07_invalid_transition_fails_closed() {
        assertThrows(IllegalStateException.class,
                () -> ServingTransitions.requireTransition(ServingState.LOADING, ServingState.DRAINING));
        assertThrows(IllegalStateException.class,
                () -> ServingTransitions.requireTransition(ServingState.FAILED, ServingState.READY));
        assertThrows(IllegalStateException.class,
                () -> ServingTransitions.requireTransition(ServingState.DRAINING, ServingState.READY));
    }

    @Test
    void test_AC3816_08_readiness_retains_complete_ticket_identity() {
        var schema = CanonicalSchema.of(List.of(
                new SchemaField("value", SchemaFieldType.FLOAT64, false)));
        var ticket = new ServingLoadTicket(
                "tenant-a", "regression", "v2", Sha256Digest.parse("b".repeat(64)),
                schema.fingerprint(), schema.fingerprint(), ActivationId.random(),
                new SparkCompatibility("3.5.1", "2.12", 21));

        var loading = ServingReadiness.loading(ticket);
        var failed = ServingReadiness.failed(ticket, ServingFailureReason.DIGEST_MISMATCH);

        assertEquals(ticket, loading.ticket());
        assertEquals(ServingState.LOADING, loading.state());
        assertEquals(ticket, failed.ticket());
        assertEquals(ServingFailureReason.DIGEST_MISMATCH, failed.reason());
        assertThrows(IllegalArgumentException.class,
                () -> new ServingReadiness(ServingState.FAILED, ticket, null));
    }

    @Test
    void test_AC3816_10_removal_requires_draining_terminal() {
        assertThrows(IllegalStateException.class,
                () -> ServingTransitions.requireRemoval(ServingState.READY));
        ServingTransitions.requireRemoval(ServingState.DRAINING);
    }
}
