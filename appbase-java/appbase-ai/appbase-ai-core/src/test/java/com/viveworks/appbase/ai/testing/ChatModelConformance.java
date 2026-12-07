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

package com.viveworks.appbase.ai.testing;

import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import org.junit.jupiter.api.Assertions;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reusable reactive contract checks for neutral and provider-specific chat models.
 * Provider leaves consume this class from the core module's {@code tests} classifier.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class ChatModelConformance {

    private ChatModelConformance() {
    }

    /**
     * Runs the complete demand, cancellation, and terminal-ordering contract.
     *
     * @param factory factory returning an isolated instrumented model per scenario
     * @param request valid request passed to every scenario
     */
    public static void verify(final ProbeFactory factory, final ChatRequest request) {
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(request, "request");
        verifySuccess(factory.success(), request);
        verifyCompletionFailure(factory.completionFailure(), request);
        verifyStreamFailure(factory.streamFailure(), request);
        verifyZeroDemand(factory.cancellation(), request);
        verifyExactDemand(factory.cancellation(), request);
        verifyCancelBeforeFirst(factory.cancellation(), request);
        verifyCancelMidstream(factory.cancellation(), request);
        verifyCompletionCancellation(factory.cancellation(), request);
    }

    private static void verifySuccess(final SuccessProbe probe, final ChatRequest request) {
        Assertions.assertTrue(probe.model().capabilities().supports(ChatCapability.COMPLETION),
                "a success model must advertise completion");
        Assertions.assertTrue(probe.model().capabilities().supports(ChatCapability.STREAMING),
                "a success model must advertise streaming");
        StepVerifier.create(probe.model().complete(request))
                .expectNext(probe.response())
                .verifyComplete();

        final AtomicBoolean terminated = new AtomicBoolean();
        final AtomicInteger postTerminalSignals = new AtomicInteger();
        StepVerifier.create(probe.model().stream(request)
                        .doOnNext(ignored -> {
                            if (terminated.get()) {
                                postTerminalSignals.incrementAndGet();
                            }
                        })
                        .doOnComplete(() -> terminated.set(true))
                        .doOnError(ignored -> terminated.set(true)))
                .expectNextSequence(probe.chunks())
                .verifyComplete();
        Assertions.assertTrue(terminated.get(), "success stream must terminate");
        Assertions.assertEquals(0, postTerminalSignals.get(),
                "no value may be observed after normal termination");
    }

    private static void verifyCompletionFailure(final FailureProbe probe,
                                                final ChatRequest request)
    {
        StepVerifier.create(probe.model().complete(request))
                .expectErrorMatches(actual -> actual == probe.failure())
                .verify();
    }

    private static void verifyStreamFailure(final FailureProbe probe, final ChatRequest request) {
        StepVerifier.create(probe.model().stream(request))
                .expectErrorMatches(actual -> actual == probe.failure())
                .verify();
    }

    private static void verifyZeroDemand(final CancellationProbe probe,
                                         final ChatRequest request)
    {
        StepVerifier.create(probe.model().stream(request), 0)
                .expectSubscription()
                .expectNoEvent(Duration.ofMillis(25))
                .thenCancel()
                .verify();
        Assertions.assertTrue(probe.streamCancelled().getAsBoolean(),
                "zero-demand cancel must reach the transport probe");
    }

    private static void verifyExactDemand(final CancellationProbe probe,
                                          final ChatRequest request)
    {
        StepVerifier.create(probe.model().stream(request), 0)
                .thenRequest(2)
                .expectNextCount(2)
                .expectNoEvent(Duration.ofMillis(25))
                .thenCancel()
                .verify();
        Assertions.assertTrue(probe.streamCancelled().getAsBoolean(),
                "midstream cancel must reach the transport probe");
    }

    private static void verifyCancelBeforeFirst(final CancellationProbe probe,
                                                final ChatRequest request)
    {
        StepVerifier.create(probe.model().stream(request), 0).thenCancel().verify();
        Assertions.assertTrue(probe.streamCancelled().getAsBoolean(),
                "early cancel must reach the transport probe");
    }

    private static void verifyCancelMidstream(final CancellationProbe probe,
                                              final ChatRequest request)
    {
        StepVerifier.create(probe.model().stream(request), 1)
                .expectNextCount(1)
                .thenCancel()
                .verify();
        Assertions.assertTrue(probe.streamCancelled().getAsBoolean(),
                "midstream cancel must reach the transport probe");
    }

    private static void verifyCompletionCancellation(final CancellationProbe probe,
                                                     final ChatRequest request)
    {
        StepVerifier.create(probe.model().complete(request)).thenCancel().verify();
        Assertions.assertTrue(probe.completionCancelled().getAsBoolean(),
                "completion cancel must reach the transport probe");
    }

    /**
     * Supplies a fresh probe so scenarios cannot share publisher state.
     */
    public interface ProbeFactory {
        /**
         * Creates an isolated successful completion/stream scenario.
         *
         * @return successful scenario
         */
        SuccessProbe success();

        /**
         * @return completion-error scenario with an identity-stable failure
         */
        FailureProbe completionFailure();

        /**
         * @return stream-error scenario with an identity-stable failure
         */
        FailureProbe streamFailure();

        /**
         * @return fresh demand/cancellation scenario
         */
        CancellationProbe cancellation();
    }

    /**
     * Expected successful completion and ordered stream values.
     *
     * @param model model under test
     * @param response expected completion value
     * @param chunks exact ordered stream values
     */
    public record SuccessProbe(ChatModel model, ChatResponse response, List<ChatChunk> chunks) {
        /** Validates expected values and copies the ordered sequence. */
        public SuccessProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(response, "response");
            chunks = List.copyOf(chunks);
            if (chunks.isEmpty()) {
                throw new IllegalArgumentException("chunks must not be empty");
            }
        }
    }

    /**
     * Error scenario whose exact failure instance must propagate unchanged.
     *
     * @param model model under test
     * @param failure exact expected failure instance
     */
    public record FailureProbe(ChatModel model, Throwable failure) {
        /** Validates the model and expected failure. */
        public FailureProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(failure, "failure");
        }
    }

    /**
     * Cancellation scenario with observations connected to the model's transport boundary.
     *
     * @param model model under test
     * @param completionCancelled completion transport cancellation observation
     * @param streamCancelled streaming transport cancellation observation
     */
    public record CancellationProbe(ChatModel model, BooleanSupplier completionCancelled,
                                    BooleanSupplier streamCancelled)
    {
        /** Validates all cancellation observations. */
        public CancellationProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(completionCancelled, "completionCancelled");
            Objects.requireNonNull(streamCancelled, "streamCancelled");
        }
    }
}
