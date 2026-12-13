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
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.blocking.BlockingChatModel;
import com.viveworks.appbase.ai.blocking.testing.BlockingChatModelConformance;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Compiles and executes the exported blocking provider conformance fixture as a separate Maven
 * consumer, mirroring {@code ChatModelConformanceConsumerTest} for the reactive module.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 */
class BlockingChatModelConformanceConsumerTest {

    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void externalTestsClassifierConsumerRunsFullContract() {
        BlockingChatModelConformance.verify(new ConsumerScenarios(), REQUEST);
    }

    private static BlockingChatModel model(final Supplier<ChatResponse> completion,
                                           final Supplier<Stream<ChatChunk>> stream)
    {
        return new BlockingChatModel() {
            @Override public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("provider", "model-1",
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }
            @Override public ChatResponse complete(final ChatRequest request) { return completion.get(); }
            @Override public Stream<ChatChunk> stream(final ChatRequest request) { return stream.get(); }
        };
    }

    private static final class ConsumerScenarios implements BlockingChatModelConformance.ProbeFactory {
        @Override public BlockingChatModelConformance.SuccessProbe success() {
            final ChatResponse response = new ChatResponse("request-1",
                    new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()), FinishReason.STOP,
                    new TokenUsage(1, 1), Map.of());
            final List<ChatChunk> chunks = List.of(
                    new ChatChunk("request-1", 0, "done", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 1, "", Optional.of(FinishReason.STOP),
                            Optional.of(new TokenUsage(1, 1)), Map.of()));
            return new BlockingChatModelConformance.SuccessProbe(
                    model(() -> response, chunks::stream), response, chunks);
        }

        @Override public BlockingChatModelConformance.FailureProbe completionFailure() {
            final ChatProviderException failure = failure(ChatErrorCode.AUTHENTICATION);
            return new BlockingChatModelConformance.FailureProbe(model(() -> {
                throw failure;
            }, Stream::empty), failure);
        }

        @Override public BlockingChatModelConformance.FailureProbe streamFailure() {
            final ChatProviderException failure = failure(ChatErrorCode.TIMEOUT);
            return new BlockingChatModelConformance.FailureProbe(model(() -> {
                throw new AssertionError("completion not under test");
            }, () -> {
                throw failure;
            }), failure);
        }

        @Override public BlockingChatModelConformance.LazyFailureProbe lazyStreamFailure() {
            final AtomicBoolean closed = new AtomicBoolean();
            final AtomicInteger pulls = new AtomicInteger();
            final ChatProviderException failure = failure(ChatErrorCode.TIMEOUT);
            final BlockingChatModel cancellable = model(() -> {
                throw new AssertionError("completion not under test");
            }, () -> Stream.generate(() -> {
                if (pulls.getAndIncrement() == 0) {
                    return new ChatChunk("request-1", 0, "chunk-0", Optional.empty(),
                            Optional.empty(), Map.of());
                }
                throw failure;
            }).onClose(() -> closed.set(true)));
            return new BlockingChatModelConformance.LazyFailureProbe(cancellable, failure, closed::get);
        }

        @Override public BlockingChatModelConformance.ClosureProbe closure() {
            final AtomicBoolean streamClosed = new AtomicBoolean();
            final List<ChatChunk> chunks = new ArrayList<>(List.of(
                    new ChatChunk("request-1", 0, "chunk-0", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 1, "chunk-1", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 2, "chunk-2", Optional.empty(), Optional.empty(), Map.of())));
            final BlockingChatModel cancellable = model(() -> {
                throw new AssertionError("completion not under test");
            }, () -> chunks.stream().onClose(() -> streamClosed.set(true)));
            return new BlockingChatModelConformance.ClosureProbe(cancellable, streamClosed::get);
        }

        private ChatProviderException failure(final ChatErrorCode code) {
            return new ChatProviderException("provider", code, RetryDirective.nonRetryable());
        }
    }
}
