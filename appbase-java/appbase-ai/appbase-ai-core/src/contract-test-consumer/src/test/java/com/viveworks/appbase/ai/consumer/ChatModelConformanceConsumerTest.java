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

package com.viveworks.appbase.ai.consumer;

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
import com.viveworks.appbase.ai.testing.ChatModelConformance;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Compiles and executes the exported provider conformance fixture as a separate Maven consumer.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 */
class ChatModelConformanceConsumerTest {

    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void externalTestsClassifierConsumerRunsFullContract() {
        ChatModelConformance.verify(new ConsumerScenarios(), REQUEST);
    }

    private static ChatModel model(final Mono<ChatResponse> completion,
                                   final Flux<ChatChunk> stream)
    {
        return new ChatModel() {
            @Override public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("provider", "model-1",
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }
            @Override public Mono<ChatResponse> complete(final ChatRequest request) { return completion; }
            @Override public Flux<ChatChunk> stream(final ChatRequest request) { return stream; }
        };
    }

    private static final class ConsumerScenarios implements ChatModelConformance.ProbeFactory {
        @Override public ChatModelConformance.SuccessProbe success() {
            final ChatResponse response = new ChatResponse("request-1",
                    new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()), FinishReason.STOP,
                    new TokenUsage(1, 1), Map.of());
            final List<ChatChunk> chunks = List.of(
                    new ChatChunk("request-1", 0, "done", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 1, "", Optional.of(FinishReason.STOP),
                            Optional.of(new TokenUsage(1, 1)), Map.of()));
            return new ChatModelConformance.SuccessProbe(model(Mono.just(response),
                    Flux.fromIterable(chunks)), response, chunks);
        }

        @Override public ChatModelConformance.FailureProbe completionFailure() {
            final ChatProviderException failure = failure(ChatErrorCode.AUTHENTICATION);
            return new ChatModelConformance.FailureProbe(model(Mono.error(failure), Flux.never()), failure);
        }

        @Override public ChatModelConformance.FailureProbe streamFailure() {
            final ChatProviderException failure = failure(ChatErrorCode.TIMEOUT);
            return new ChatModelConformance.FailureProbe(model(Mono.never(), Flux.error(failure)), failure);
        }

        @Override public ChatModelConformance.CancellationProbe cancellation() {
            final AtomicBoolean completionCancelled = new AtomicBoolean();
            final AtomicBoolean streamCancelled = new AtomicBoolean();
            final ChatModel cancellable = model(Mono.<ChatResponse>never()
                            .doOnCancel(() -> completionCancelled.set(true)),
                    Flux.range(0, 3)
                            .map(index -> new ChatChunk("request-1", index, "chunk-" + index,
                                    Optional.empty(), Optional.empty(), Map.of()))
                            .doOnCancel(() -> streamCancelled.set(true)));
            return new ChatModelConformance.CancellationProbe(cancellable,
                    completionCancelled::get, streamCancelled::get);
        }

        private ChatProviderException failure(final ChatErrorCode code) {
            return new ChatProviderException("provider", code, RetryDirective.nonRetryable());
        }
    }
}
