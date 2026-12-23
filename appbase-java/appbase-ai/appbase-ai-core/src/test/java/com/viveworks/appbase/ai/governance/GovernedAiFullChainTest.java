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

package com.viveworks.appbase.ai.governance;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.budget.BudgetOutcomeClassifier;
import com.viveworks.appbase.ai.budget.BudgetScope;
import com.viveworks.appbase.ai.budget.BudgetingChatModel;
import com.viveworks.appbase.ai.budget.InMemoryBudgetLedger;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Terminal integration coverage for the composed governance and budget chain. */
class GovernedAiFullChainTest {

    private static final String PII = "jane@example.com";
    private static final BudgetScope SCOPE = new BudgetScope("tenant", "principal", "chat");
    private static final ChatModelCapabilities CAPABILITIES = new ChatModelCapabilities(
            "fixture", "model", Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));

    @Test
    void test_AC3296_1_completeAndStreamSuccessUseSafeBoundariesAndActualUsage() {
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatModel provider = model(
                request -> {
                    assertSafeRequest(request);
                    return Mono.just(response(request.requestId(), "answer " + PII));
                },
                request -> {
                    assertSafeRequest(request);
                    return Flux.just(chunk(request.requestId(), 0, "answer " + PII, false),
                            chunk(request.requestId(), 1, "", true));
                });
        final ChatModel chain = chain(provider, ledger, events);

        StepVerifier.create(chain.complete(request("success-complete")))
                .assertNext(response -> assertSafe(response.message().content()))
                .verifyComplete();
        StepVerifier.create(chain.stream(request("success-stream")).collectList())
                .assertNext(chunks -> {
                    assertFalse(chunks.isEmpty());
                    chunks.forEach(chunk -> assertNoPii(chunk.content()));
                    assertTrue(chunks.stream().map(ChatChunk::content)
                            .anyMatch(content -> content.contains("[REDACTED_EMAIL]")));
                    assertTrue(chunks.stream().anyMatch(chunk ->
                            chunk.finishReason().isPresent()));
                })
                .verifyComplete();

        assertEquals(90, ledger.availableUnits(SCOPE));
        assertOutcomes(events, ChatTelemetryEvent.Outcome.SUCCESS,
                ChatTelemetryEvent.Outcome.SUCCESS);
    }

    @Test
    void test_AC3296_1_missingPolicyAndCredentialsNeverConsumeBudget() {
        final AtomicInteger calls = new AtomicInteger();
        final ChatModel poison = model(request -> {
            calls.incrementAndGet();
            return Mono.error(new AssertionError("provider must not be called"));
        }, request -> {
            calls.incrementAndGet();
            return Flux.error(new AssertionError("provider must not be called"));
        });
        final InMemoryBudgetLedger refusedLedger = InMemoryBudgetLedger.withLimit(SCOPE, 5);
        final ChatModel refused = chain(poison, refusedLedger, new ArrayList<>());

        StepVerifier.create(refused.complete(request("policy-complete")))
                .verifyError(ChatRedactionException.class);
        StepVerifier.create(refused.stream(request("policy-stream")))
                .verifyError(ChatRedactionException.class);
        assertEquals(0, calls.get());
        assertEquals(5, refusedLedger.availableUnits(SCOPE));

        final ChatProviderException missingCredentials = failure(ChatErrorCode.AUTHENTICATION);
        final ChatModel credentialFailure = model(
                request -> Mono.error(missingCredentials),
                request -> Flux.error(missingCredentials));
        final InMemoryBudgetLedger credentialLedger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final ChatModel credentialChain = chain(credentialFailure, credentialLedger,
                new ArrayList<>());

        StepVerifier.create(credentialChain.complete(request("credential-complete")))
                .expectErrorMatches(GovernedAiFullChainTest::isAuthenticationFailure)
                .verify();
        StepVerifier.create(credentialChain.stream(request("credential-stream")))
                .expectErrorMatches(GovernedAiFullChainTest::isAuthenticationFailure)
                .verify();
        assertEquals(100, credentialLedger.availableUnits(SCOPE));
    }

    @Test
    void test_AC3296_1_providerFailureIsSafeAndConservativelyCharged() {
        final ChatProviderException unavailable = failure(ChatErrorCode.PROVIDER_UNAVAILABLE);
        final ChatModel provider = model(request -> Mono.error(unavailable),
                request -> Flux.error(unavailable));
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatModel chain = chain(provider, ledger, events);

        StepVerifier.create(chain.complete(request("failure-complete")))
                .expectErrorMatches(GovernedAiFullChainTest::isUnavailableFailure)
                .verify();
        StepVerifier.create(chain.stream(request("failure-stream")))
                .expectErrorMatches(GovernedAiFullChainTest::isUnavailableFailure)
                .verify();

        assertEquals(80, ledger.availableUnits(SCOPE));
        assertOutcomes(events, ChatTelemetryEvent.Outcome.ERROR,
                ChatTelemetryEvent.Outcome.ERROR);
        events.forEach(event -> assertFalse(event.toString().contains(PII)));
    }

    @Test
    void test_AC3296_1_cancellationIsObservedAndConservativelyCharged() {
        final ChatModel provider = model(request -> Mono.never(), request -> Flux.concat(
                Flux.just(chunk(request.requestId(), 0, "partial " + PII, false)),
                Flux.never()));
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatModel chain = chain(provider, ledger, events);

        StepVerifier.create(chain.complete(request("cancel-complete"))).thenCancel().verify();
        StepVerifier.create(chain.stream(request("cancel-stream")))
                .assertNext(chunk -> assertNoPii(chunk.content()))
                .thenCancel()
                .verify();

        assertEquals(80, ledger.availableUnits(SCOPE));
        assertOutcomes(events, ChatTelemetryEvent.Outcome.CANCELLED,
                ChatTelemetryEvent.Outcome.CANCELLED);
    }

    @Test
    void test_AC3296_1_ambiguousCompletionAndStreamKeepTheirReservationsCharged() {
        final ChatModel provider = model(request -> Mono.empty(), request -> Flux.just(
                new ChatChunk(request.requestId(), 0, "done", Optional.of(FinishReason.STOP),
                        Optional.empty(), Map.of())));
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(SCOPE, 100);
        final ChatModel chain = chain(provider, ledger, new ArrayList<>());

        StepVerifier.create(chain.complete(request("ambiguous-complete")))
                .expectErrorMatches(failure ->
                        failure instanceof ChatProviderException providerFailure &&
                                providerFailure.errorCode() == ChatErrorCode.INVALID_RESPONSE)
                .verify();
        StepVerifier.create(chain.stream(request("ambiguous-stream")))
                .expectNextCount(1)
                .verifyComplete();

        assertEquals(80, ledger.availableUnits(SCOPE));
    }

    private static ChatModel chain(final ChatModel provider, final InMemoryBudgetLedger ledger,
                                   final List<ChatTelemetryEvent> events)
    {
        final BudgetingChatModel budgeted = new BudgetingChatModel(provider, ledger, SCOPE,
                request -> 10, BudgetOutcomeClassifier.conservativeDefault());
        return new GovernedChatModel(budgeted, new DefaultChatRedactor(), events::add,
                Set.of("fixture"), Set.of("model"));
    }

    private static ChatModel model(final CompleteCall complete, final StreamCall stream) {
        return new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return CAPABILITIES;
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return complete.apply(request);
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return stream.apply(request);
            }
        };
    }

    private static ChatRequest request(final String requestId) {
        return new ChatRequest(requestId, "model",
                List.of(new ChatMessage(ChatRole.USER, "question from " + PII, Map.of())),
                Map.of());
    }

    private static ChatResponse response(final String requestId, final String content) {
        return new ChatResponse(requestId, new ChatMessage(ChatRole.ASSISTANT, content, Map.of()),
                FinishReason.STOP, new TokenUsage(2, 3), Map.of());
    }

    private static ChatChunk chunk(final String requestId, final long sequence,
                                   final String content, final boolean terminal)
    {
        return new ChatChunk(requestId, sequence, content,
                terminal ? Optional.of(FinishReason.STOP) : Optional.empty(),
                terminal ? Optional.of(new TokenUsage(2, 3)) : Optional.empty(), Map.of());
    }

    private static ChatProviderException failure(final ChatErrorCode code) {
        return new ChatProviderException("fixture", code, RetryDirective.nonRetryable());
    }

    private static boolean isAuthenticationFailure(final Throwable failure) {
        return failure instanceof ChatProviderException providerFailure &&
                providerFailure.errorCode() == ChatErrorCode.AUTHENTICATION &&
                "redacted-provider".equals(providerFailure.provider());
    }

    private static boolean isUnavailableFailure(final Throwable failure) {
        return failure instanceof ChatProviderException providerFailure &&
                providerFailure.errorCode() == ChatErrorCode.PROVIDER_UNAVAILABLE &&
                "redacted-provider".equals(providerFailure.provider()) &&
                !providerFailure.toString().contains(PII);
    }

    private static void assertSafeRequest(final ChatRequest request) {
        assertSafe(request.messages().get(0).content());
    }

    private static void assertSafe(final String value) {
        assertNoPii(value);
        assertTrue(value.contains("[REDACTED_EMAIL]"));
    }

    private static void assertNoPii(final String value) {
        assertFalse(value.contains(PII));
    }

    private static void assertOutcomes(final List<ChatTelemetryEvent> events,
                                       final ChatTelemetryEvent.Outcome first,
                                       final ChatTelemetryEvent.Outcome second)
    {
        assertEquals(2, events.size());
        assertEquals(first, events.get(0).outcome());
        assertEquals(second, events.get(1).outcome());
    }

    @FunctionalInterface
    private interface CompleteCall {
        Mono<ChatResponse> apply(ChatRequest request);
    }

    @FunctionalInterface
    private interface StreamCall {
        Flux<ChatChunk> apply(ChatRequest request);
    }
}
