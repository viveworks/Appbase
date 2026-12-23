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

package com.viveworks.appbase.ai.anthropic;

import com.anthropic.core.http.AsyncStreamResponse;
import com.anthropic.core.http.Headers;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageDeltaUsage;
import com.anthropic.models.messages.RawContentBlockDelta;
import com.anthropic.models.messages.RawContentBlockDeltaEvent;
import com.anthropic.models.messages.RawMessageDeltaEvent;
import com.anthropic.models.messages.RawMessageStartEvent;
import com.anthropic.models.messages.RawMessageStopEvent;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.anthropic.models.messages.TextDelta;
import com.anthropic.models.messages.Usage;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.testing.ProviderLeafConformance;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnthropicChatModelTest {

    private static final String MODEL = "claude-test";
    private static final ChatRequest REQUEST = new ChatRequest("request-1", MODEL,
            List.of(new ChatMessage(ChatRole.SYSTEM, "policy", Map.of()),
                    new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    private static final TokenUsage USAGE = new TokenUsage(7, 5);
    private static final ChatResponse RESPONSE = new ChatResponse("request-1",
            new ChatMessage(ChatRole.ASSISTANT, "hello back", Map.of()), FinishReason.STOP,
            USAGE, Map.of());
    private static final List<ChatChunk> CHUNKS = List.of(
            new ChatChunk("request-1", 0, "hello ", Optional.empty(), Optional.empty(), Map.of()),
            new ChatChunk("request-1", 1, "back", Optional.empty(), Optional.empty(), Map.of()),
            new ChatChunk("request-1", 2, "", Optional.of(FinishReason.STOP),
                    Optional.of(USAGE), Map.of()));

    @Test
    void passesIdenticalProviderLeafConformance() {
        ProviderLeafConformance.verify(new Fixtures(), REQUEST, RESPONSE, CHUNKS);
    }

    private static final class Fixtures implements ProviderLeafConformance.ProbeFactory {
        @Override
        public ChatModel success() {
            return model(completed(message()), () -> new FakeStream<>(streamEvents(), true));
        }

        @Override
        public ChatModel malformed() {
            final Message malformed = mock(Message.class);
            when(malformed.content()).thenReturn(List.of());
            return model(completed(malformed), () -> new FakeStream<>(List.of(), true));
        }

        @Override
        public ChatModel authentication() {
            return failed(serviceFailure(401, null));
        }

        @Override
        public ChatModel throttled() {
            return failed(serviceFailure(429, "3"));
        }

        @Override
        public ChatModel negativeRetryAfter() {
            return failed(serviceFailure(429, "-1"));
        }

        @Override
        public ChatModel timeout() {
            return failed(new TimeoutException("secret provider timeout detail"));
        }

        @Override
        public ProviderLeafConformance.CancellationProbe cancellation() {
            final CompletableFuture<Message> future = new CompletableFuture<>();
            final FakeStream<RawMessageStreamEvent> stream = new FakeStream<>(List.of(), false);
            final ChatModel model = model(future, () -> stream);
            return new ProviderLeafConformance.CancellationProbe(model, future::isCancelled,
                    stream.closed::get);
        }

        private ChatModel failed(final Throwable failure) {
            return model(CompletableFuture.failedFuture(failure),
                    () -> new FakeStream<>(List.of(), true));
        }
    }

    private static AnthropicChatModel model(final CompletableFuture<Message> completion,
                                            final Supplier<AsyncStreamResponse<RawMessageStreamEvent>> stream)
    {
        return new AnthropicChatModel(new AnthropicAsyncTransport() {
            @Override
            public CompletableFuture<Message> complete(final MessageCreateParams params) {
                return completion;
            }

            @Override
            public AsyncStreamResponse<RawMessageStreamEvent> stream(
                    final MessageCreateParams params)
            {
                return stream.get();
            }
        }, MODEL, 64);
    }

    private static CompletableFuture<Message> completed(final Message value) {
        return CompletableFuture.completedFuture(value);
    }

    private static Message message() {
        final Message message = mock(Message.class);
        final ContentBlock block = mock(ContentBlock.class);
        final TextBlock text = mock(TextBlock.class);
        when(message.content()).thenReturn(List.of(block));
        when(block.text()).thenReturn(Optional.of(text));
        when(text.text()).thenReturn("hello back");
        when(message.stopReason()).thenReturn(Optional.of(StopReason.END_TURN));
        final Usage usage = usage();
        when(message.usage()).thenReturn(usage);
        return message;
    }

    private static List<RawMessageStreamEvent> streamEvents() {
        return List.of(startEvent(), contentEvent("hello "), contentEvent("back"), deltaEvent(),
                stopEvent());
    }

    private static RawMessageStreamEvent startEvent() {
        final RawMessageStreamEvent event = emptyEvent();
        final RawMessageStartEvent start = mock(RawMessageStartEvent.class);
        final Message message = mock(Message.class);
        final Usage usage = usage();
        when(message.usage()).thenReturn(usage);
        when(start.message()).thenReturn(message);
        when(event.messageStart()).thenReturn(Optional.of(start));
        return event;
    }

    private static RawMessageStreamEvent contentEvent(final String content) {
        final RawMessageStreamEvent event = emptyEvent();
        final RawContentBlockDeltaEvent block = mock(RawContentBlockDeltaEvent.class);
        final RawContentBlockDelta delta = mock(RawContentBlockDelta.class);
        final TextDelta text = mock(TextDelta.class);
        when(text.text()).thenReturn(content);
        when(delta.text()).thenReturn(Optional.of(text));
        when(block.delta()).thenReturn(delta);
        when(event.contentBlockDelta()).thenReturn(Optional.of(block));
        return event;
    }

    private static RawMessageStreamEvent deltaEvent() {
        final RawMessageStreamEvent event = emptyEvent();
        final RawMessageDeltaEvent delta = mock(RawMessageDeltaEvent.class);
        final RawMessageDeltaEvent.Delta details = mock(RawMessageDeltaEvent.Delta.class);
        final MessageDeltaUsage usage = mock(MessageDeltaUsage.class);
        when(details.stopReason()).thenReturn(Optional.of(StopReason.END_TURN));
        when(usage.outputTokens()).thenReturn(5L);
        when(delta.delta()).thenReturn(details);
        when(delta.usage()).thenReturn(usage);
        when(event.messageDelta()).thenReturn(Optional.of(delta));
        return event;
    }

    private static RawMessageStreamEvent stopEvent() {
        final RawMessageStreamEvent event = emptyEvent();
        final RawMessageStopEvent stop = mock(RawMessageStopEvent.class);
        when(event.messageStop()).thenReturn(Optional.of(stop));
        return event;
    }

    private static RawMessageStreamEvent emptyEvent() {
        final RawMessageStreamEvent event = mock(RawMessageStreamEvent.class);
        when(event.messageStart()).thenReturn(Optional.empty());
        when(event.contentBlockDelta()).thenReturn(Optional.empty());
        when(event.messageDelta()).thenReturn(Optional.empty());
        when(event.messageStop()).thenReturn(Optional.empty());
        return event;
    }

    private static Usage usage() {
        final Usage usage = mock(Usage.class);
        when(usage.inputTokens()).thenReturn(7L);
        when(usage.outputTokens()).thenReturn(5L);
        when(usage.cacheCreationInputTokens()).thenReturn(Optional.empty());
        when(usage.cacheReadInputTokens()).thenReturn(Optional.empty());
        return usage;
    }

    private static AnthropicServiceException serviceFailure(final int status,
                                                            final String retryAfter)
    {
        final AnthropicServiceException failure = mock(AnthropicServiceException.class);
        when(failure.statusCode()).thenReturn(status);
        final Headers.Builder headers = Headers.builder();
        if (retryAfter != null) {
            headers.put("retry-after", retryAfter);
        }
        when(failure.headers()).thenReturn(headers.build());
        return failure;
    }

    private static final class FakeStream<T> implements AsyncStreamResponse<T> {
        private final List<T> values;
        private final boolean complete;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final CompletableFuture<Void> completion = new CompletableFuture<>();

        private FakeStream(final List<T> values, final boolean complete) {
            this.values = List.copyOf(values);
            this.complete = complete;
        }

        @Override
        public AsyncStreamResponse<T> subscribe(final Handler<? super T> handler) {
            values.forEach(handler::onNext);
            if (complete) {
                handler.onComplete(Optional.empty());
                completion.complete(null);
            }
            return this;
        }

        @Override
        public AsyncStreamResponse<T> subscribe(final Handler<? super T> handler,
                                                final java.util.concurrent.Executor executor)
        {
            executor.execute(() -> subscribe(handler));
            return this;
        }

        @Override
        public CompletableFuture<Void> onCompleteFuture() {
            return completion;
        }

        @Override
        public void close() {
            closed.set(true);
            completion.complete(null);
        }
    }
}
