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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Proves {@link AiCloudBoundaryContractTest}'s shared assertion is not vacuous: it must actually
 * reject {@link LeakyFixtureChatModel}, the fixture that skips {@link CloudToAiFailureTranslator}
 * entirely, not merely accept {@link CompliantFixtureChatModel} (see
 * {@link CompliantFixtureChatModelContractTest}). Covers both the synchronous
 * client-acquisition-failure path and the asynchronous call-failure path (round-1 review finding
 * H1/H2: a contract assertion that only ever exercised the synchronous path would pass a leak on
 * the asynchronous one too).
 *
 * <p>Deliberately does NOT extend {@link AiCloudBoundaryContractTest} as a JUnit test class --
 * that would also re-run its base {@code @Test} methods against this leaky setup as separate,
 * genuinely-and-permanently failing tests. Instead, an anonymous probe instance is built purely
 * to reach the exposed {@code public final} assertion and invoke it directly, from ordinary
 * {@code @Test} methods that themselves assert the expected failure.
 *
 * @author Navaneeth Mysore G
 */
class LeakyFixtureChatModelMutationTest {

    private static AiCloudBoundaryContractTest<FixtureProviderClient> newProbe() {
        return new AiCloudBoundaryContractTest<>() {
            @Override
            protected CloudCredentialReference reference() {
                return new CloudCredentialReference(CloudProvider.AWS, "tenant-a", "fixture-ref");
            }

            @Override
            protected ChatModel modelFor(final AiCloudClientScope<FixtureProviderClient> scope) {
                return new LeakyFixtureChatModel(scope);
            }

            @Override
            protected ChatRequest sampleRequest() {
                return new ChatRequest("req-1", "fixture-model",
                        List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
            }

            @Override
            protected AiCloudCallDeadline deadline() {
                return AiCloudCallDeadline.of(Duration.ofMillis(50));
            }

            @Override
            public ChatModel modelOverAnAsynchronouslyFailingCall() {
                final FixtureProviderClient client = new FixtureProviderClient() {
                    @Override
                    public Mono<String> complete() {
                        return Mono.error(CloudClientException.forOperation(
                                "complete", reference(), new RuntimeException(PLANTED_SECRET)));
                    }

                    @Override
                    public Flux<String> stream() {
                        return Flux.error(CloudClientException.forOperation(
                                "stream", reference(), new RuntimeException(PLANTED_SECRET)));
                    }
                };
                return modelFor(new AiCloudClientScope<>(credentialReference -> client, reference()));
            }

            @Override
            protected HangingCallProbe hangingCallProbe() {
                final AtomicBoolean cancelled = new AtomicBoolean();
                final FixtureProviderClient client = new FixtureProviderClient() {
                    @Override
                    public Mono<String> complete() {
                        return Mono.<String>never().doOnCancel(() -> cancelled.set(true));
                    }

                    @Override
                    public Flux<String> stream() {
                        return Flux.<String>never().doOnCancel(() -> cancelled.set(true));
                    }
                };
                final ChatModel model = modelFor(new AiCloudClientScope<>(credentialReference -> client, reference()));
                return new HangingCallProbe(model, cancelled);
            }
        };
    }

    @Test
    void theSharedAssertionRejectsALeafThatSkipsTranslationOnAcquisitionFailure() {
        final AiCloudBoundaryContractTest<FixtureProviderClient> probe = newProbe();
        Assertions.assertThrows(AssertionError.class,
                () -> probe.assertFailureTranslated(probe.buildModelOverAFailingFactory().complete(probeSampleRequest())),
                "the shared boundary contract must fail against a leaf that never translates a " +
                        "synchronous acquisition failure -- it passing here would mean the " +
                        "contract itself is vacuous");
    }

    @Test
    void theSharedAssertionRejectsALeafThatSkipsTranslationOnAnAsynchronousCallFailure() {
        final AiCloudBoundaryContractTest<FixtureProviderClient> probe = newProbe();
        final ChatModel leakyModel = probe.modelOverAnAsynchronouslyFailingCall();
        Assertions.assertThrows(AssertionError.class,
                () -> probe.assertFailureTranslated(leakyModel.complete(probeSampleRequest())),
                "the shared boundary contract must fail against a leaf that never translates an " +
                        "asynchronous call failure -- it passing here would mean the contract's " +
                        "H1 fix is itself vacuous");
    }

    /**
     * Round-2 review finding H1: a leaf can bound {@code complete()} with
     * {@link AiCloudCallDeadline} and simply omit it from {@code stream()} (a very plausible
     * leaf bug, since the two call styles are implemented separately); the shared
     * deadline/cancellation assertion must catch that omission when exercised against
     * {@code stream()} specifically, not only against {@code complete()}. {@code complete()} is
     * irrelevant to this mutation and is never invoked.
     */
    @Test
    void theSharedStreamingDeadlineAssertionRejectsALeafThatOmitsTheDeadlineOnlyFromStream() {
        final ChatModel unboundedStreamModel = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                throw new UnsupportedOperationException("not exercised by this mutation");
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                throw new UnsupportedOperationException("not exercised by this mutation");
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                // Deliberately NOT bounded by any AiCloudCallDeadline -- the mutation under test.
                return Flux.never();
            }
        };

        final AiCloudBoundaryContractTest<FixtureProviderClient> probe = newProbe();
        final AtomicBoolean neverCancelled = new AtomicBoolean();
        Assertions.assertThrows(AssertionError.class,
                () -> probe.assertHangingPublisherIsBoundedAndCancelled(
                        () -> unboundedStreamModel.stream(probeSampleRequest()), neverCancelled, "stream()"),
                "the shared streaming deadline/cancellation assertion must fail against a leaf " +
                        "that never bounds stream() with a deadline -- it passing here would mean " +
                        "the round-2 H1 fix is itself vacuous");
    }

    private static ChatRequest probeSampleRequest() {
        return new ChatRequest("req-1", "fixture-model",
                List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    }
}
