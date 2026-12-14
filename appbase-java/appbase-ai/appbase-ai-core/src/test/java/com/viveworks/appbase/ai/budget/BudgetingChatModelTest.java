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
import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BudgetingChatModelTest {

    private static final BudgetEstimator FIXED_ESTIMATE_10 = request -> 10L;

    @Test
    void successfulCompleteReconcilesActualUsageNotEstimate() {
        final BudgetScope scope = scope("complete-actual");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatResponse response = responseWithUsage("req-1", new TokenUsage(3, 5));
        final BudgetingChatModel model = new BudgetingChatModel(successModel(response, List.of()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1"))).expectNext(response).verifyComplete();

        assertEquals(92, ledger.availableUnits(scope),
                "actual usage of 8 tokens must replace the 10-unit estimate, leaving 92 of 100");
    }

    @Test
    void successfulStreamReconcilesActualUsageFromTerminalChunk() {
        final BudgetScope scope = scope("stream-actual");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final List<ChatChunk> chunks = List.of(
                new ChatChunk("req-1", 0, "part", Optional.empty(), Optional.empty(), Map.of()),
                new ChatChunk("req-1", 1, "", Optional.of(FinishReason.STOP),
                        Optional.of(new TokenUsage(2, 4)), Map.of()));
        final BudgetingChatModel model = new BudgetingChatModel(successModel(null, chunks), ledger,
                scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1"))).expectNextSequence(chunks).verifyComplete();

        assertEquals(94, ledger.availableUnits(scope),
                "actual usage of 6 tokens must replace the 10-unit estimate, leaving 94 of 100");
    }

    @Test
    void streamWithoutTerminalUsageReconcilesAsAmbiguousNotAsFree() {
        final BudgetScope scope = scope("stream-ambiguous");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final List<ChatChunk> chunks = List.of(
                new ChatChunk("req-1", 0, "part", Optional.empty(), Optional.empty(), Map.of()),
                new ChatChunk("req-1", 1, "", Optional.of(FinishReason.STOP), Optional.empty(), Map.of()));
        final BudgetingChatModel model = new BudgetingChatModel(successModel(null, chunks), ledger,
                scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1"))).expectNextSequence(chunks).verifyComplete();

        assertEquals(90, ledger.availableUnits(scope),
                "a stream that never reports terminal usage must keep its estimate charged as " +
                        "ambiguous, not be optimistically released");
    }

    @Test
    void refusedReservationPerformsZeroProviderCalls() {
        final BudgetScope scope = scope("refused-zero-calls");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 5);
        final PoisonChatModel poison = new PoisonChatModel();
        final BudgetingChatModel completeModel = new BudgetingChatModel(poison, ledger, scope,
                FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(completeModel.complete(request("req-1")))
                .verifyError(BudgetOverrunException.class);
        assertEquals(0, poison.invocationCount(),
                "a refused reservation must never reach the wrapped provider");
        assertEquals(5, ledger.availableUnits(scope));

        StepVerifier.create(completeModel.stream(request("req-2")))
                .verifyError(BudgetOverrunException.class);
        assertEquals(0, poison.invocationCount(),
                "a refused reservation must never reach the wrapped provider, for streaming either");
    }

    @Test
    void authorizationHappensBeforeProviderIoNotAfter() {
        final BudgetScope scope = scope("authz-before-io");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 10);
        final ChatResponse response = responseWithUsage("req-dup", new TokenUsage(1, 1));
        final BudgetingChatModel firstCall = new BudgetingChatModel(successModel(response, List.of()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());
        StepVerifier.create(firstCall.complete(request("req-dup"))).expectNext(response).verifyComplete();

        // The request identity is already settled. A second authorization attempt for it must be
        // refused before the provider is ever reached -- even though this provider, if it were
        // reached, would otherwise succeed immediately.
        final PoisonChatModel poison = new PoisonChatModel();
        final BudgetingChatModel secondCall = new BudgetingChatModel(poison, ledger, scope,
                FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(secondCall.complete(request("req-dup")))
                .verifyError(DuplicateReservationException.class);
        assertEquals(0, poison.invocationCount(),
                "authorization must be refused before the provider is ever invoked, not after");
    }

    @Test
    void completionCancellationAfterSubscriptionReconcilesAmbiguousNotReleased() {
        final BudgetScope scope = scope("complete-cancel");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.never(), Flux.never()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1"))).thenCancel().verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a cancellation after subscription is not proof the provider did zero billable " +
                        "work, so the estimate must stay charged as ambiguous, not be released");
    }

    @Test
    void streamCancellationBeforeAnyChunkReconcilesAmbiguousNotReleased() {
        final BudgetScope scope = scope("stream-cancel-before-chunk");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.never(), Flux.never()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1")), 0).thenCancel().verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a stream cancelled before any chunk is observed must stay ambiguous, not be " +
                        "optimistically released");
    }

    @Test
    void streamCancellationAfterNonTerminalChunkReconcilesAmbiguousNotReleased() {
        final BudgetScope scope = scope("stream-cancel-midway");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatChunk first = new ChatChunk("req-1", 0, "part", Optional.empty(), Optional.empty(),
                Map.of());
        final Flux<ChatChunk> endless = Flux.concat(Flux.just(first), Flux.never());
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.never(), endless), ledger,
                scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1")), 1).expectNextCount(1).thenCancel().verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a stream cancelled after a chunk with no reported usage must stay ambiguous -- " +
                        "the provider may already have performed billable work the chunk never " +
                        "disclosed -- rather than being released as free");
    }

    @Test
    void streamCancellationAfterTerminalUsageChunkChargesActualUsageInstead() {
        final BudgetScope scope = scope("stream-cancel-after-terminal-usage");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatChunk terminalWithUsage = new ChatChunk("req-1", 0, "", Optional.of(FinishReason.STOP),
                Optional.of(new TokenUsage(2, 4)), Map.of());
        final Flux<ChatChunk> endless = Flux.concat(Flux.just(terminalWithUsage), Flux.never());
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.never(), endless), ledger,
                scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1")), 1).expectNextCount(1).thenCancel().verify();

        assertEquals(94, ledger.availableUnits(scope),
                "a stream cancelled after it already captured a terminal usage-bearing chunk must " +
                        "charge that real usage instead of falling back to ambiguous");
    }

    @Test
    void providerFailureKnownNonBillableIsReleasedRestoringBudget() {
        final BudgetScope scope = scope("failure-released");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatProviderException failure = new ChatProviderException("provider",
                ChatErrorCode.AUTHENTICATION, RetryDirective.nonRetryable());
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.error(failure), Flux.never()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1")))
                .expectErrorMatches(actual -> actual == failure)
                .verify();

        assertEquals(100, ledger.availableUnits(scope),
                "a definitely-non-billable provider failure must release its reservation in full");
    }

    @Test
    void providerFailureAmbiguousKeepsEstimateCharged() {
        final BudgetScope scope = scope("failure-ambiguous");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatProviderException failure = new ChatProviderException("provider",
                ChatErrorCode.TIMEOUT, RetryDirective.retryableDelayUnknown());
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.error(failure), Flux.never()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1")))
                .expectErrorMatches(actual -> actual == failure)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a timeout cannot be told apart from the provider having actually run, so its " +
                        "estimate must stay charged rather than be optimistically released");
    }

    @Test
    void nonProviderFailureIsTreatedAsAmbiguousByDefault() {
        final BudgetScope scope = scope("failure-unmapped");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final RuntimeException failure = new IllegalStateException("unexpected");
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.error(failure), Flux.never()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1")))
                .expectErrorMatches(actual -> actual == failure)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "an unmapped non-provider failure must default to ambiguous, not be released");
    }

    @Test
    void completeSynchronousThrowFromDelegateStillReconcilesAndPropagatesTheFailure() {
        final BudgetScope scope = scope("complete-sync-throw");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final RuntimeException failure = new IllegalStateException("provider exploded synchronously");
        final BudgetingChatModel model = new BudgetingChatModel(throwingModel(failure), ledger, scope,
                FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1")))
                .expectErrorMatches(actual -> actual == failure)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a synchronous throw from the delegate must still reconcile the reservation " +
                        "conservatively instead of stranding it ACTIVE");
    }

    @Test
    void completeNullPublisherFromDelegateStillReconcilesAndFailsTheCaller() {
        final BudgetScope scope = scope("complete-null-publisher");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetingChatModel model = new BudgetingChatModel(model(null, Flux.never()), ledger,
                scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1")))
                .expectError(ChatProviderException.class)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a null publisher from the delegate must still reconcile the reservation " +
                        "conservatively rather than NPE out with the reservation left ACTIVE");
    }

    @Test
    void streamSynchronousThrowFromDelegateStillReconcilesAndPropagatesTheFailure() {
        final BudgetScope scope = scope("stream-sync-throw");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final RuntimeException failure = new IllegalStateException("provider exploded synchronously");
        final BudgetingChatModel model = new BudgetingChatModel(throwingModel(failure), ledger, scope,
                FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1")))
                .expectErrorMatches(actual -> actual == failure)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a synchronous throw from the delegate's stream must still reconcile the " +
                        "reservation conservatively instead of stranding it ACTIVE");
    }

    @Test
    void streamNullPublisherFromDelegateStillReconcilesAndFailsTheCaller() {
        final BudgetScope scope = scope("stream-null-publisher");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.never(), null), ledger,
                scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.stream(request("req-1")))
                .expectError(ChatProviderException.class)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "a null publisher from the delegate's stream must still reconcile the " +
                        "reservation conservatively rather than NPE out with the reservation left " +
                        "ACTIVE");
    }

    @Test
    void emptyCompletionReconcilesAsInvalidOutcomeRatherThanLeavingReservationActive() {
        final BudgetScope scope = scope("complete-empty");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetingChatModel model = new BudgetingChatModel(model(Mono.empty(), Flux.never()),
                ledger, scope, FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        StepVerifier.create(model.complete(request("req-1")))
                .expectError(ChatProviderException.class)
                .verify();

        assertEquals(90, ledger.availableUnits(scope),
                "an empty completion publisher must still reconcile -- conservatively -- rather " +
                        "than leave the reservation ACTIVE indefinitely");
    }

    @Test
    void concurrentDuplicateCallsAtTheDecoratorRefuseTheSecondAndChargeExactlyOnce() throws Exception {
        final BudgetScope scope = scope("concurrent-duplicate-decorator");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetEstimator contentLengthEstimator = request ->
                request.messages().get(0).content().length();
        final CountDownLatch delegateEntered = new CountDownLatch(1);
        final CountDownLatch releaseDelegate = new CountDownLatch(1);
        final AtomicInteger invocations = new AtomicInteger();
        final ChatResponse response = responseWithUsage("req-shared", new TokenUsage(1, 1));
        final ChatModel blockingOnceDelegate = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("blocking", "model-1",
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                invocations.incrementAndGet();
                return Mono.fromCallable(() -> {
                    delegateEntered.countDown();
                    releaseDelegate.await(10, TimeUnit.SECONDS);
                    return response;
                }).subscribeOn(Schedulers.boundedElastic());
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.never();
            }
        };
        final BudgetingChatModel model = new BudgetingChatModel(blockingOnceDelegate, ledger, scope,
                contentLengthEstimator, BudgetOutcomeClassifier.conservativeDefault());

        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Future<ChatResponse> first = executor.submit(() ->
                    model.complete(request("req-shared", "short")).block(Duration.ofSeconds(10)));
            assertTrue(delegateEntered.await(10, TimeUnit.SECONDS),
                    "the first call must have reached the delegate before the second races it");

            final Future<RuntimeException> second = executor.submit(() -> attemptCompleteExpectingFailure(
                    model, request("req-shared", "a much longer mismatched request body")));
            final RuntimeException secondOutcome = second.get(10, TimeUnit.SECONDS);
            releaseDelegate.countDown();
            final ChatResponse firstOutcome = first.get(10, TimeUnit.SECONDS);

            assertEquals(response, firstOutcome);
            assertTrue(secondOutcome instanceof ConcurrentDuplicateCallException,
                    "the concurrently duplicated call must be refused before reaching the provider");
            assertEquals(1, invocations.get(),
                    "exactly one provider invocation must happen per key while a reservation is " +
                            "in flight");
            assertEquals(98, ledger.availableUnits(scope),
                    "exactly one reconciliation -- the winner's real usage -- must apply to the " +
                            "shared key");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentDuplicateCallsAcrossTwoDecoratorInstancesSharingOneLedgerRefuseTheSecond()
            throws Exception
    {
        final BudgetScope scope = scope("concurrent-duplicate-cross-decorator");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final BudgetEstimator contentLengthEstimator = request ->
                request.messages().get(0).content().length();
        final CountDownLatch delegateEntered = new CountDownLatch(1);
        final CountDownLatch releaseDelegate = new CountDownLatch(1);
        final AtomicInteger invocations = new AtomicInteger();
        final ChatResponse response = responseWithUsage("req-shared", new TokenUsage(1, 1));
        final ChatModel blockingOnceDelegate = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("blocking", "model-1",
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                invocations.incrementAndGet();
                return Mono.fromCallable(() -> {
                    delegateEntered.countDown();
                    releaseDelegate.await(10, TimeUnit.SECONDS);
                    return response;
                }).subscribeOn(Schedulers.boundedElastic());
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.never();
            }
        };
        // Two independent decorator instances, deliberately not sharing any object other than the
        // ledger and the scope -- instance-local single-flight tracking would miss this race.
        final BudgetingChatModel firstDecorator = new BudgetingChatModel(blockingOnceDelegate, ledger,
                scope, contentLengthEstimator, BudgetOutcomeClassifier.conservativeDefault());
        final BudgetingChatModel secondDecorator = new BudgetingChatModel(blockingOnceDelegate, ledger,
                scope, contentLengthEstimator, BudgetOutcomeClassifier.conservativeDefault());

        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Future<ChatResponse> first = executor.submit(() ->
                    firstDecorator.complete(request("req-shared", "short")).block(Duration.ofSeconds(10)));
            assertTrue(delegateEntered.await(10, TimeUnit.SECONDS),
                    "the first call must have reached the delegate before the second races it");

            final Future<RuntimeException> second = executor.submit(() -> attemptCompleteExpectingFailure(
                    secondDecorator, request("req-shared", "a much longer mismatched request body")));
            final RuntimeException secondOutcome = second.get(10, TimeUnit.SECONDS);
            releaseDelegate.countDown();
            final ChatResponse firstOutcome = first.get(10, TimeUnit.SECONDS);

            assertEquals(response, firstOutcome);
            assertTrue(secondOutcome instanceof ConcurrentDuplicateCallException,
                    "a second decorator instance wrapping the same ledger must refuse the same " +
                            "in-flight key just as a second call on the same instance would -- " +
                            "single-flight tracking must be shared by ledger, not per instance");
            assertEquals(1, invocations.get(),
                    "exactly one provider invocation must happen per key, even split across two " +
                            "decorator instances wrapping the same ledger");
            assertEquals(98, ledger.availableUnits(scope),
                    "exactly one reconciliation -- the winner's real usage -- must apply to the " +
                            "shared key");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void capabilitiesDelegatesToTheWrappedModel() {
        final BudgetScope scope = scope("capabilities");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatModelCapabilities capabilities = new ChatModelCapabilities("provider", "model",
                Set.of(ChatCapability.COMPLETION));
        final ChatModel delegate = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return capabilities;
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return Mono.never();
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.never();
            }
        };
        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, scope,
                FIXED_ESTIMATE_10, BudgetOutcomeClassifier.conservativeDefault());

        assertEquals(capabilities, model.capabilities());
    }

    @Test
    void constructorAndCallsRejectNullArguments() {
        final BudgetScope scope = scope("null-args");
        final InMemoryBudgetLedger ledger = InMemoryBudgetLedger.withLimit(scope, 100);
        final ChatModel delegate = model(Mono.never(), Flux.never());
        final BudgetOutcomeClassifier classifier = BudgetOutcomeClassifier.conservativeDefault();

        assertThrows(ChatValidationException.class,
                () -> new BudgetingChatModel(null, ledger, scope, FIXED_ESTIMATE_10, classifier));
        assertThrows(ChatValidationException.class,
                () -> new BudgetingChatModel(delegate, null, scope, FIXED_ESTIMATE_10, classifier));
        assertThrows(ChatValidationException.class,
                () -> new BudgetingChatModel(delegate, ledger, null, FIXED_ESTIMATE_10, classifier));
        assertThrows(ChatValidationException.class,
                () -> new BudgetingChatModel(delegate, ledger, scope, null, classifier));
        assertThrows(ChatValidationException.class,
                () -> new BudgetingChatModel(delegate, ledger, scope, FIXED_ESTIMATE_10, null));

        final BudgetingChatModel model = new BudgetingChatModel(delegate, ledger, scope,
                FIXED_ESTIMATE_10, classifier);
        assertThrows(ChatValidationException.class, () -> model.complete(null));
        assertThrows(ChatValidationException.class, () -> model.stream(null));
    }

    private static BudgetScope scope(final String name) {
        return new BudgetScope("tenant-1", "principal-1", name);
    }

    /**
     * Blocks on {@code model.complete(request)}, returning the {@link RuntimeException} it
     * fails with instead of letting it propagate, or {@code null} if it succeeds. Used to race a
     * concurrently duplicated call from a background thread without that thread's failure being
     * swallowed by the executor.
     */
    @SuppressWarnings("checkstyle:IllegalCatch")
    private static RuntimeException attemptCompleteExpectingFailure(final BudgetingChatModel model,
                                                                     final ChatRequest request)
    {
        try {
            model.complete(request).block(Duration.ofSeconds(10));
            return null;
        } catch (final RuntimeException failure) {
            return failure;
        }
    }

    private static ChatRequest request(final String requestId) {
        return request(requestId, "hello");
    }

    private static ChatRequest request(final String requestId, final String content) {
        return new ChatRequest(requestId, "model-1",
                List.of(new ChatMessage(ChatRole.USER, content, Map.of())), Map.of());
    }

    private static ChatResponse responseWithUsage(final String requestId, final TokenUsage usage) {
        return new ChatResponse(requestId, new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()),
                FinishReason.STOP, usage, Map.of());
    }

    private static ChatModel successModel(final ChatResponse response, final List<ChatChunk> chunks) {
        return model(response == null ? Mono.never() : Mono.just(response),
                chunks.isEmpty() ? Flux.never() : Flux.fromIterable(chunks));
    }

    private static ChatModel model(final Mono<ChatResponse> completion, final Flux<ChatChunk> stream) {
        return new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("test", "model-1", Set.of(ChatCapability.COMPLETION,
                        ChatCapability.STREAMING));
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return completion;
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return stream;
            }
        };
    }

    /**
     * A provider whose {@code complete}/{@code stream} methods throw {@code failure} directly,
     * synchronously, rather than returning an error publisher -- modelling a provider adapter bug
     * that escapes before any publisher is ever assembled.
     */
    private static ChatModel throwingModel(final RuntimeException failure) {
        return new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("throwing", "model-1",
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                throw failure;
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                throw failure;
            }
        };
    }

    /**
     * A provider that must never be reached. Any invocation throws immediately, so a mutation
     * that moves authorization after provider I/O -- or a refusal that silently allows the call
     * through -- fails the test with this provider's own assertion, never with the refusal's
     * expected policy exception.
     */
    private static final class PoisonChatModel implements ChatModel {

        private final AtomicInteger invocations = new AtomicInteger();

        @Override
        public ChatModelCapabilities capabilities() {
            return new ChatModelCapabilities("poison", "model-1", Set.of(ChatCapability.COMPLETION,
                    ChatCapability.STREAMING));
        }

        @Override
        public Mono<ChatResponse> complete(final ChatRequest request) {
            invocations.incrementAndGet();
            throw new AssertionError("provider must never be invoked when the reservation is refused");
        }

        @Override
        public Flux<ChatChunk> stream(final ChatRequest request) {
            invocations.incrementAndGet();
            throw new AssertionError("provider must never be invoked when the reservation is refused");
        }

        int invocationCount() {
            return invocations.get();
        }
    }
}
