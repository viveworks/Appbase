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

package com.viveworks.appbase.ai.blocking.consumer;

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
import com.viveworks.appbase.ai.blocking.BlockingChatModel;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves {@code ChatModel} (reactive, {@code appbase-ai-core}) and {@code BlockingChatModel}
 * (synchronous, {@code appbase-ai-core-blocking}) accept and reject the identical request shapes,
 * validation bounds, and error taxonomy -- the review's AC8-at-N01-stage requirement that both
 * API styles are governed by the same contract shape, short of the N02-N06 budget/redaction/leaf
 * wiring tier which neither module has yet. Both styles consume the exact same neutral
 * {@code ChatRequest}/{@code ChatResponse}/{@code ChatChunk}/{@code ChatProviderException} types
 * from {@code appbase-ai-core}: no model class is duplicated between the two modules.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 */
class DualApiSharedContractConsumerTest {

    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void bothApiStylesProduceTheIdenticalSuccessfulResponseAndChunks() {
        final ChatResponse response = new ChatResponse("request-1",
                new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()), FinishReason.STOP,
                new TokenUsage(3, 4), Map.of());
        final List<ChatChunk> chunks = List.of(
                new ChatChunk("request-1", 0, "do", Optional.empty(), Optional.empty(), Map.of()),
                new ChatChunk("request-1", 1, "ne", Optional.empty(), Optional.empty(), Map.of()),
                new ChatChunk("request-1", 2, "", Optional.of(FinishReason.STOP),
                        Optional.of(new TokenUsage(3, 4)), Map.of()));

        final ChatModel reactive = reactiveModel(Mono.just(response), Flux.fromIterable(chunks));
        final BlockingChatModel blocking = blockingModel(() -> response, chunks::stream);

        StepVerifier.create(reactive.complete(REQUEST)).expectNext(response).verifyComplete();
        assertEquals(response, blocking.complete(REQUEST));

        StepVerifier.create(reactive.stream(REQUEST)).expectNextSequence(chunks).verifyComplete();
        try (Stream<ChatChunk> stream = blocking.stream(REQUEST)) {
            assertEquals(chunks, stream.toList());
        }
    }

    @Test
    void bothApiStylesPropagateTheIdenticalProviderFailureTaxonomy() {
        final ChatProviderException completionFailure = new ChatProviderException("provider",
                ChatErrorCode.AUTHENTICATION, RetryDirective.nonRetryable());
        final ChatProviderException streamFailure = new ChatProviderException("provider",
                ChatErrorCode.THROTTLED, RetryDirective.retryableDelayUnknown());

        final ChatModel reactive = reactiveModel(Mono.error(completionFailure), Flux.error(streamFailure));
        final BlockingChatModel blocking = blockingModel(() -> {
            throw completionFailure;
        }, () -> {
            throw streamFailure;
        });

        StepVerifier.create(reactive.complete(REQUEST))
                .expectErrorMatches(actual -> actual == completionFailure)
                .verify();
        final Throwable blockingCompletionFailure = assertThrows(Throwable.class,
                () -> blocking.complete(REQUEST));
        assertSame(completionFailure, blockingCompletionFailure);
        assertEquals(completionFailure.errorCode(), ((ChatProviderException) blockingCompletionFailure).errorCode());

        StepVerifier.create(reactive.stream(REQUEST))
                .expectErrorMatches(actual -> actual == streamFailure)
                .verify();
        final Throwable blockingStreamFailure = assertThrows(Throwable.class,
                () -> blocking.stream(REQUEST));
        assertSame(streamFailure, blockingStreamFailure);
        assertEquals(streamFailure.errorCode(), ((ChatProviderException) blockingStreamFailure).errorCode());
    }

    @Test
    void bothApiStylesShareTheIdenticalRequestValidationBounds() {
        // Both ChatModel#complete/#stream and BlockingChatModel#complete/#stream accept a
        // ChatRequest parameter of the exact same appbase-ai-core type (never a duplicated,
        // blocking-module-local request model), so a request valid for one is valid for the
        // other by construction, and the SAME validation failure below rejects it before either
        // style's model is ever invoked.
        assertThrows(ChatValidationException.class,
                () -> new ChatRequest("request-1", "model-1", List.of(), Map.of()));
        assertThrows(ChatValidationException.class,
                () -> new ChatRequest("request-1", "model-1",
                        List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), null));
        // appbase-ai-core's package-private ChatLimits.MAX_CONTENT_LENGTH (65_536) is not visible
        // from this external consumer module; one character past it is still enough to prove the
        // bound is enforced identically for both API styles' shared ChatMessage type.
        assertThrows(ChatValidationException.class,
                () -> new ChatMessage(ChatRole.USER, "x".repeat(65_536 + 1), Map.of()));

        // The one successfully constructed request is then equally acceptable to both styles.
        final ChatRequest valid = new ChatRequest("request-1", "model-1",
                List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
        final ChatResponse response = new ChatResponse("request-1",
                new ChatMessage(ChatRole.ASSISTANT, "hi", Map.of()), FinishReason.STOP,
                new TokenUsage(1, 1), Map.of());
        StepVerifier.create(reactiveModel(Mono.just(response), Flux.empty()).complete(valid))
                .expectNext(response)
                .verifyComplete();
        assertEquals(response, blockingModel(() -> response, Stream::empty).complete(valid));
    }

    private static ChatModel reactiveModel(final Mono<ChatResponse> completion, final Flux<ChatChunk> stream) {
        return new ChatModel() {
            @Override public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }
            @Override public Mono<ChatResponse> complete(final ChatRequest request) { return completion; }
            @Override public Flux<ChatChunk> stream(final ChatRequest request) { return stream; }
        };
    }

    private static BlockingChatModel blockingModel(final java.util.function.Supplier<ChatResponse> completion,
                                                    final java.util.function.Supplier<Stream<ChatChunk>> stream)
    {
        return new BlockingChatModel() {
            @Override public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }
            @Override public ChatResponse complete(final ChatRequest request) { return completion.get(); }
            @Override public Stream<ChatChunk> stream(final ChatRequest request) { return stream.get(); }
        };
    }

    private static ChatModelCapabilities capabilitiesValue() {
        return new ChatModelCapabilities("provider", "model-1",
                Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
    }
}
