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

package com.viveworks.appbase.ai.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.Usage;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * N02's cancellation/failure/overrun probes for {@link BudgetingChatModel}, driving it against
 * {@link TestChatModel} and a real {@link InMemoryBudgetLedger} so settlement is observed end to end.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class BudgetingChatModelTest {

    private static final BudgetIdentityResolver FIXED_IDENTITY =
            request -> new BudgetIdentity("tenant-1", "principal-1", "scope-1", "request-1");
    private static final UsageEstimator FIXED_ESTIMATE =
            request -> new Usage(1, 1, 2, new BigDecimal("1.00"));

    private static ChatRequest aRequest() {
        return new ChatRequest("stub-model", List.of(new ChatMessage(ChatRole.USER, "hi")), null, null, Map.of());
    }

    private static ChatResponse aResponse(final String costUsd) {
        return new ChatResponse(
                new ChatMessage(ChatRole.ASSISTANT, "ok"), FinishReason.STOP,
                new Usage(1, 1, 2, new BigDecimal(costUsd)));
    }

    @Test
    void aSuccessfulCompleteReconcilesWithTheResponsesActualUsage() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final TestChatModel delegate = new TestChatModel(Mono.just(aResponse("0.40")), Flux.empty());
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, FIXED_IDENTITY, FIXED_ESTIMATE);

        StepVerifier.create(model.complete(aRequest()))
                .expectNextMatches(response -> response.usage().costUsd().compareTo(new BigDecimal("0.40")) == 0)
                .verifyComplete();
        assertEquals(1, delegate.completeSubscriptionCount());
    }

    @Test
    void aProviderFailureReconcilesWithZeroUsageAndStillPropagatesTheError() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final ChatProviderException providerError =
                new ChatProviderException("test", "AUTH", "nope", false);
        final TestChatModel delegate = new TestChatModel(Mono.error(providerError), Flux.empty());
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, FIXED_IDENTITY, FIXED_ESTIMATE);

        StepVerifier.create(model.complete(aRequest()))
                .expectErrorMatches(providerError::equals)
                .verify();
        // The reservation it made is fully settled at zero cost; the next 1.00 reservation still fits
        // inside a 10.00 cap after a prior refused/near-zero spend, proving nothing was double-counted.
        final BudgetReservation again =
                ledger.reserve(new BudgetIdentity("tenant-1", "principal-1", "scope-1", "request-2"),
                        new Usage(1, 1, 2, new BigDecimal("9.60"))).block();
        assertEquals(new BigDecimal("9.60"), again.estimatedUsage().costUsd());
    }

    @Test
    void cancellingAnInFlightCompleteReconcilesAsAmbiguousNotAsZeroCost() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("1.00"));
        final TestChatModel delegate = new TestChatModel(Mono.never(), Flux.empty());
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, FIXED_IDENTITY, FIXED_ESTIMATE);

        StepVerifier.create(model.complete(aRequest())).thenCancel().verify(Duration.ofSeconds(5));

        // Settlement on cancel runs synchronously on the cancelling thread here (neither the delegate
        // nor the ledger introduces a scheduler hop), so it has already landed once verify() returns.
        // The bucket stays fully committed to the estimate: an ambiguous outcome is never collapsed to
        // zero cost, so no further reservation fits.
        StepVerifier.create(ledger.reserve(
                        FIXED_IDENTITY.resolve(aRequest()), new Usage(1, 1, 2, new BigDecimal("0.01"))))
                .expectError(BudgetExceededException.class)
                .verify();
    }

    @Test
    void aRefusedReservationNeverInvokesTheDelegate() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(BigDecimal.ZERO);
        final TestChatModel delegate = new TestChatModel(Mono.just(aResponse("0.00")), Flux.empty());
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, FIXED_IDENTITY, FIXED_ESTIMATE);

        assertThrows(BudgetExceededException.class, () -> model.complete(aRequest()).block());
        assertEquals(0, delegate.completeSubscriptionCount());
    }

    @Test
    void aSuccessfulStreamReconcilesWithTheTerminalChunksUsage() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final ChatChunk nonTerminal = new ChatChunk("partial", null, null);
        final ChatChunk terminal = new ChatChunk(
                "", FinishReason.STOP, new Usage(1, 1, 2, new BigDecimal("0.30")));
        final TestChatModel delegate = new TestChatModel(
                Mono.just(aResponse("0.00")), Flux.just(nonTerminal, terminal));
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, FIXED_IDENTITY, FIXED_ESTIMATE);

        StepVerifier.create(model.stream(aRequest())).expectNextCount(2).verifyComplete();
        assertEquals(1, delegate.streamSubscriptionCount());

        // Settlement runs synchronously here too: the 1.00 estimate reconciled down to the terminal
        // chunk's 0.30 actual, so 9.70 of the 10.00 cap is free again.
        final BudgetReservation again = ledger.reserve(
                FIXED_IDENTITY.resolve(aRequest()), new Usage(1, 1, 2, new BigDecimal("9.70"))).block();
        assertEquals(new BigDecimal("9.70"), again.estimatedUsage().costUsd());
    }

    @Test
    void capabilitiesDelegatesUnchanged() {
        final InMemoryBudgetLedger ledger = new InMemoryBudgetLedger(new BigDecimal("10.00"));
        final TestChatModel delegate = new TestChatModel(Mono.just(aResponse("0.00")), Flux.empty());
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, FIXED_IDENTITY, FIXED_ESTIMATE);
        assertInstanceOf(ChatModelCapabilities.class, model.capabilities());
    }
}
