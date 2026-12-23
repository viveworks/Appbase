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

import com.anthropic.core.http.StreamResponse;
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
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnthropicBlockingChatModelTest {

    private static final String MODEL = "claude-test";
    private static final ChatRequest REQUEST = new ChatRequest("request-1", MODEL,
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void usesNativeSynchronousTransportForCompletionAndCloseableStreaming() {
        final AtomicBoolean closed = new AtomicBoolean();
        final AnthropicBlockingChatModel model = new AnthropicBlockingChatModel(
                new AnthropicBlockingTransport() {
                    @Override
                    public Message complete(final MessageCreateParams params) {
                        return message();
                    }

                    @Override
                    public StreamResponse<RawMessageStreamEvent> stream(
                            final MessageCreateParams params)
                    {
                        return new FakeStream(streamEvents(), closed);
                    }
                }, MODEL, 64);

        assertEquals("hello back", model.complete(REQUEST).message().content());
        try (Stream<ChatChunk> chunks = model.stream(REQUEST)) {
            final List<ChatChunk> values = chunks.toList();
            assertEquals(2, values.size());
            assertEquals(Optional.of(FinishReason.STOP), values.getLast().finishReason());
            assertEquals(Optional.of(new TokenUsage(7, 5)), values.getLast().usage());
        }
        assertTrue(closed.get());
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
        return List.of(startEvent(), contentEvent(), deltaEvent(), stopEvent());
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

    private static RawMessageStreamEvent contentEvent() {
        final RawMessageStreamEvent event = emptyEvent();
        final RawContentBlockDeltaEvent block = mock(RawContentBlockDeltaEvent.class);
        final RawContentBlockDelta delta = mock(RawContentBlockDelta.class);
        final TextDelta text = mock(TextDelta.class);
        when(text.text()).thenReturn("hello back");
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

    private record FakeStream(List<RawMessageStreamEvent> values, AtomicBoolean closed)
            implements StreamResponse<RawMessageStreamEvent>
    {
        @Override
        public Stream<RawMessageStreamEvent> stream() {
            return values.stream();
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
