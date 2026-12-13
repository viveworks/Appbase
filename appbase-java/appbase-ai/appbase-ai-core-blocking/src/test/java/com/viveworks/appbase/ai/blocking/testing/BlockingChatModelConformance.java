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

package com.viveworks.appbase.ai.blocking.testing;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.blocking.BlockingChatModel;
import org.junit.jupiter.api.Assertions;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

/**
 * Reusable synchronous contract checks for neutral and provider-specific blocking chat models.
 * Mirrors {@code com.viveworks.appbase.ai.testing.ChatModelConformance}'s reactive contract
 * (success, completion/stream failure, early-close transport release) in the opposite,
 * blocking-only direction. Provider leaves consume this class from this module's {@code tests}
 * classifier.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class BlockingChatModelConformance {

    private BlockingChatModelConformance() {
    }

    /**
     * Runs the complete success, failure, and stream-closure contract.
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
        verifyLazyStreamFailure(factory.lazyStreamFailure(), request);
        verifyCloseBeforeFirst(factory.closure(), request);
        verifyCloseMidstream(factory.closure(), request);
    }

    private static void verifySuccess(final SuccessProbe probe, final ChatRequest request) {
        Assertions.assertTrue(probe.model().capabilities().supports(ChatCapability.COMPLETION),
                "a success model must advertise completion");
        Assertions.assertTrue(probe.model().capabilities().supports(ChatCapability.STREAMING),
                "a success model must advertise streaming");
        Assertions.assertEquals(probe.response(), probe.model().complete(request));

        try (Stream<ChatChunk> stream = probe.model().stream(request)) {
            Assertions.assertEquals(probe.chunks(), stream.toList());
        }
    }

    private static void verifyCompletionFailure(final FailureProbe probe, final ChatRequest request) {
        final Throwable thrown = Assertions.assertThrows(Throwable.class,
                () -> probe.model().complete(request));
        Assertions.assertSame(probe.failure(), thrown);
    }

    private static void verifyStreamFailure(final FailureProbe probe, final ChatRequest request) {
        final Throwable thrown = Assertions.assertThrows(Throwable.class,
                () -> probe.model().stream(request));
        Assertions.assertSame(probe.failure(), thrown);
    }

    /**
     * A {@link Stream} is lazy: {@link BlockingChatModel#stream} returning normally only proves
     * the stream was constructed, not that the provider has produced anything yet. This checks
     * the other, more common failure shape -- the stream opens successfully and the provider
     * fails later, during iteration or a terminal operation -- and that closing the stream (as a
     * caller's try-with-resources must) still reaches the transport probe on that path.
     */
    private static void verifyLazyStreamFailure(final LazyFailureProbe probe, final ChatRequest request) {
        try (Stream<ChatChunk> stream = probe.model().stream(request)) {
            final Throwable thrown = Assertions.assertThrows(Throwable.class, stream::toList,
                    "a provider failure during traversal must surface from the terminal " +
                            "operation, not from the lazy stream() call itself");
            Assertions.assertSame(probe.failure(), thrown);
        }
        Assertions.assertTrue(probe.closed().getAsBoolean(),
                "closing a stream that failed during traversal must still release the transport");
    }

    private static void verifyCloseBeforeFirst(final ClosureProbe probe, final ChatRequest request) {
        try (Stream<ChatChunk> stream = probe.model().stream(request)) {
            // Deliberately not consumed: closing without iterating must still release the transport.
            Assertions.assertNotNull(stream);
        }
        Assertions.assertTrue(probe.streamClosed().getAsBoolean(),
                "an unconsumed, closed stream must reach the transport probe");
    }

    private static void verifyCloseMidstream(final ClosureProbe probe, final ChatRequest request) {
        try (Stream<ChatChunk> stream = probe.model().stream(request)) {
            Assertions.assertTrue(stream.findFirst().isPresent());
        }
        Assertions.assertTrue(probe.streamClosed().getAsBoolean(),
                "a partially consumed, closed stream must reach the transport probe");
    }

    /**
     * Supplies a fresh probe so scenarios cannot share stream state.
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
         * @return stream-error scenario with an identity-stable failure, failing eagerly from
         *     the {@code stream()} call itself
         */
        FailureProbe streamFailure();

        /**
         * @return stream-error scenario where {@code stream()} returns successfully and the
         *     identity-stable failure instead surfaces lazily, during iteration/a terminal
         *     operation, with a transport-closure observation
         */
        LazyFailureProbe lazyStreamFailure();

        /**
         * @return fresh early-close scenario
         */
        ClosureProbe closure();
    }

    /**
     * Expected successful completion and ordered stream values.
     *
     * @param model model under test
     * @param response expected completion value
     * @param chunks exact ordered stream values
     */
    public record SuccessProbe(BlockingChatModel model, ChatResponse response, List<ChatChunk> chunks) {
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
    public record FailureProbe(BlockingChatModel model, Throwable failure) {
        /** Validates the model and expected failure. */
        public FailureProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(failure, "failure");
        }
    }

    /**
     * Error scenario whose exact failure instance must surface from a terminal operation on an
     * already-successfully-returned stream, with an observation connected to the model's
     * transport boundary so closing after that failure can be proven to release it.
     *
     * @param model model under test
     * @param failure exact expected failure instance, thrown lazily during traversal
     * @param closed streaming transport closure observation
     */
    public record LazyFailureProbe(BlockingChatModel model, Throwable failure, BooleanSupplier closed) {
        /** Validates the model, expected failure, and closure observation. */
        public LazyFailureProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(failure, "failure");
            Objects.requireNonNull(closed, "closed");
        }
    }

    /**
     * Early-close scenario with an observation connected to the model's transport boundary.
     *
     * @param model model under test
     * @param streamClosed streaming transport closure observation
     */
    public record ClosureProbe(BlockingChatModel model, BooleanSupplier streamClosed) {
        /** Validates all closure observations. */
        public ClosureProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(streamClosed, "streamClosed");
        }
    }
}
