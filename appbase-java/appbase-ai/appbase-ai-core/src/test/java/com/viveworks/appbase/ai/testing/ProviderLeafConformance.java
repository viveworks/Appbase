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

import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import org.junit.jupiter.api.Assertions;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Identical provider-leaf fixtures for success, malformed wire data, failure translation,
 * retry-after propagation, timeout, cancellation, streamed chunks, and actual usage.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ProviderLeafConformance {

    private ProviderLeafConformance() {
    }

    /**
     * Runs the complete provider-leaf contract against isolated scenarios.
     *
     * @param factory provider-specific wire fixture factory
     * @param request shared neutral request
     * @param expectedResponse expected mapped completion
     * @param expectedChunks expected mapped streaming sequence
     */
    public static void verify(final ProbeFactory factory, final ChatRequest request,
                              final ChatResponse expectedResponse,
                              final List<ChatChunk> expectedChunks)
    {
        Objects.requireNonNull(factory, "factory");
        StepVerifier.create(factory.success().complete(request))
                .expectNext(expectedResponse).verifyComplete();
        StepVerifier.create(factory.success().stream(request))
                .expectNextSequence(expectedChunks).verifyComplete();
        verifyFailure(factory.malformed().complete(request), ChatErrorCode.INVALID_RESPONSE,
                false, null);
        verifyFailure(factory.authentication().complete(request), ChatErrorCode.AUTHENTICATION,
                false, null);
        verifyFailure(factory.throttled().complete(request), ChatErrorCode.THROTTLED, true,
                Duration.ofSeconds(3));
        verifyFailure(factory.negativeRetryAfter().complete(request), ChatErrorCode.THROTTLED,
                true, null);
        verifyFailure(factory.timeout().complete(request), ChatErrorCode.TIMEOUT, true, null);

        final CancellationProbe completion = factory.cancellation();
        StepVerifier.create(completion.model().complete(request)).thenCancel().verify();
        Assertions.assertTrue(completion.completionCancelled().getAsBoolean(),
                "completion cancellation must reach the provider transport");

        final CancellationProbe streaming = factory.cancellation();
        StepVerifier.create(streaming.model().stream(request), 0).thenCancel().verify();
        Assertions.assertTrue(streaming.streamCancelled().getAsBoolean(),
                "stream cancellation must close the provider transport");
    }

    private static void verifyFailure(final reactor.core.publisher.Mono<ChatResponse> result,
                                      final ChatErrorCode code, final boolean retryable,
                                      final Duration delay)
    {
        StepVerifier.create(result).expectErrorSatisfies(error -> {
            final ChatProviderException failure =
                    Assertions.assertInstanceOf(ChatProviderException.class, error);
            Assertions.assertEquals(code, failure.errorCode());
            Assertions.assertEquals(retryable, failure.retryable());
            Assertions.assertEquals(delay, failure.retryDirective().delay().orElse(null));
            Assertions.assertFalse(failure.toString().contains("secret"));
        }).verify();
    }

    /** Supplies isolated provider-specific wire scenarios. */
    public interface ProbeFactory {
        /**
         * Returns a successful complete and stream model.
         *
         * @return successful complete and stream model
         */
        ChatModel success();

        /**
         * Returns a model receiving malformed provider data.
         *
         * @return model receiving malformed provider data
         */
        ChatModel malformed();

        /**
         * Returns a model receiving a provider authentication failure.
         *
         * @return model receiving a provider authentication failure
         */
        ChatModel authentication();

        /**
         * Returns a model receiving throttling with a retry-after value.
         *
         * @return model receiving throttling with a three-second retry-after
         */
        ChatModel throttled();

        /**
         * Returns a model receiving throttling with invalid negative retry guidance.
         *
         * @return model receiving throttling with discarded negative retry guidance
         */
        ChatModel negativeRetryAfter();

        /**
         * Returns a model receiving a transport timeout.
         *
         * @return model receiving a transport timeout
         */
        ChatModel timeout();

        /**
         * Returns a cancellable complete and stream model.
         *
         * @return cancellable complete and stream model
         */
        CancellationProbe cancellation();
    }

    /**
     * Provider transport cancellation observations.
     *
     * @param model model wired to cancellable operations
     * @param completionCancelled completion future cancellation observation
     * @param streamCancelled stream close observation
     */
    public record CancellationProbe(ChatModel model, BooleanSupplier completionCancelled,
                                    BooleanSupplier streamCancelled)
    {
        /** Validates the probe. */
        public CancellationProbe {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(completionCancelled, "completionCancelled");
            Objects.requireNonNull(streamCancelled, "streamCancelled");
        }
    }
}
