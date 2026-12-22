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

package com.viveworks.appbase.ai.blocking;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.budget.BlockingBudgetingChatModel;
import com.viveworks.appbase.ai.budget.BudgetOutcomeClassifier;
import com.viveworks.appbase.ai.budget.BudgetScope;
import com.viveworks.appbase.ai.budget.InMemoryBudgetLedger;
import com.viveworks.appbase.ai.governance.BlockingGovernedChatModel;
import com.viveworks.appbase.ai.governance.ChatTelemetryEvent;
import com.viveworks.appbase.ai.governance.DefaultChatRedactor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockingGovernanceParityTest {

    private static final BudgetScope SCOPE = new BudgetScope("tenant", "principal", "chat");
    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, "api_key=secret-value", Map.of())), Map.of());
    private static final TokenUsage USAGE = new TokenUsage(3, 2);

    @Test
    void budgetAuthorizesBeforeNativeDelegateAndReconcilesActualUsage() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 20);
        final AtomicInteger calls = new AtomicInteger();
        final BlockingChatModel delegate = model(calls);
        final BlockingBudgetingChatModel governed = new BlockingBudgetingChatModel(
                delegate, ledger, SCOPE, ignored -> 10,
                BudgetOutcomeClassifier.conservativeDefault());

        assertEquals(USAGE, governed.complete(REQUEST).usage());
        assertEquals(15, ledger.availableUnits(SCOPE));
        assertEquals(1, calls.get());
    }

    @Test
    void redactsBothDirectionsAndEmitsContentFreeTelemetry() {
        final List<ChatTelemetryEvent> telemetry = new ArrayList<>();
        final BlockingGovernedChatModel governed = new BlockingGovernedChatModel(
                model(new AtomicInteger()), new DefaultChatRedactor(), telemetry::add,
                Set.of("test"), Set.of("model-1"));

        final ChatResponse response = governed.complete(REQUEST);
        assertFalse(response.message().content().contains("secret-value"));
        assertEquals(1, telemetry.size());
        assertEquals(ChatTelemetryEvent.Outcome.SUCCESS, telemetry.getFirst().outcome());
        assertEquals(Optional.of(USAGE), telemetry.getFirst().usage());
    }

    @Test
    void earlyStreamCloseReconcilesConservativelyAndClosesNativeStream() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 20);
        final AtomicInteger closes = new AtomicInteger();
        final BlockingChatModel delegate = new BlockingChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }

            @Override
            public ChatResponse complete(final ChatRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Stream<ChatChunk> stream(final ChatRequest request) {
                return Stream.generate(() -> new ChatChunk(request.requestId(), 0, "chunk",
                        Optional.empty(), Optional.empty(), Map.of())).onClose(closes::incrementAndGet);
            }
        };
        final BlockingBudgetingChatModel governed = new BlockingBudgetingChatModel(
                delegate, ledger, SCOPE, ignored -> 10,
                BudgetOutcomeClassifier.conservativeDefault());

        try (Stream<ChatChunk> stream = governed.stream(REQUEST)) {
            assertTrue(stream.findFirst().isPresent());
        }
        assertEquals(10, ledger.availableUnits(SCOPE));
        assertEquals(1, closes.get());
    }

    private BlockingChatModel model(final AtomicInteger calls) {
        return new BlockingChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }

            @Override
            public ChatResponse complete(final ChatRequest request) {
                calls.incrementAndGet();
                return new ChatResponse(request.requestId(),
                        new ChatMessage(ChatRole.ASSISTANT, "token=secret-value", Map.of()),
                        FinishReason.STOP, USAGE, Map.of());
            }

            @Override
            public Stream<ChatChunk> stream(final ChatRequest request) {
                return Stream.of(new ChatChunk(request.requestId(), 0, "token=secret-value",
                        Optional.empty(), Optional.empty(), Map.of()),
                        new ChatChunk(request.requestId(), 1, "", Optional.of(FinishReason.STOP),
                                Optional.of(USAGE), Map.of()));
            }
        };
    }

    private ChatModelCapabilities capabilitiesValue() {
        return new ChatModelCapabilities("test", "model-1",
                Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
    }
}
