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

package com.viveworks.appbase.ai.openai;

import com.openai.core.http.StreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.completions.CompletionUsage;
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

class OpenAiBlockingChatModelTest {

    private static final String MODEL = "gpt-test";
    private static final ChatRequest REQUEST = new ChatRequest("request-1", MODEL,
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void usesNativeSynchronousTransportForCompletionAndCloseableStreaming() {
        final AtomicBoolean closed = new AtomicBoolean();
        final OpenAiBlockingChatModel model = new OpenAiBlockingChatModel(
                new OpenAiBlockingTransport() {
                    @Override
                    public ChatCompletion complete(final ChatCompletionCreateParams params) {
                        return completion();
                    }

                    @Override
                    public StreamResponse<ChatCompletionChunk> stream(
                            final ChatCompletionCreateParams params)
                    {
                        return new FakeStream(streamChunks(), closed);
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

    private static ChatCompletion completion() {
        final ChatCompletion completion = mock(ChatCompletion.class);
        final ChatCompletion.Choice choice = mock(ChatCompletion.Choice.class);
        final ChatCompletionMessage message = mock(ChatCompletionMessage.class);
        when(completion.choicesOrThrow()).thenReturn(List.of(choice));
        when(choice.messageOrThrow()).thenReturn(message);
        when(message.content()).thenReturn(Optional.of("hello back"));
        when(choice.finishReasonOrThrow()).thenReturn(ChatCompletion.Choice.FinishReason.STOP);
        final CompletionUsage usage = usage();
        when(completion.usageOrThrow()).thenReturn(usage);
        return completion;
    }

    private static List<ChatCompletionChunk> streamChunks() {
        final ChatCompletionChunk content = mock(ChatCompletionChunk.class);
        final ChatCompletionChunk.Choice contentChoice = mock(ChatCompletionChunk.Choice.class);
        final ChatCompletionChunk.Choice.Delta contentDelta = mock(ChatCompletionChunk.Choice.Delta.class);
        when(content.choicesOrThrow()).thenReturn(List.of(contentChoice));
        when(contentChoice.deltaOrThrow()).thenReturn(contentDelta);
        when(contentDelta.content()).thenReturn(Optional.of("hello back"));
        when(contentChoice.finishReason()).thenReturn(Optional.empty());
        when(content.usage()).thenReturn(Optional.empty());

        final ChatCompletionChunk terminal = mock(ChatCompletionChunk.class);
        final ChatCompletionChunk.Choice terminalChoice = mock(ChatCompletionChunk.Choice.class);
        final ChatCompletionChunk.Choice.Delta terminalDelta = mock(ChatCompletionChunk.Choice.Delta.class);
        when(terminal.choicesOrThrow()).thenReturn(List.of(terminalChoice));
        when(terminalChoice.deltaOrThrow()).thenReturn(terminalDelta);
        when(terminalDelta.content()).thenReturn(Optional.empty());
        when(terminalChoice.finishReason()).thenReturn(
                Optional.of(ChatCompletionChunk.Choice.FinishReason.STOP));
        final CompletionUsage usage = usage();
        when(terminal.usage()).thenReturn(Optional.of(usage));
        return List.of(content, terminal);
    }

    private static CompletionUsage usage() {
        final CompletionUsage usage = mock(CompletionUsage.class);
        when(usage.promptTokens()).thenReturn(Optional.of(7L));
        when(usage.completionTokens()).thenReturn(Optional.of(5L));
        return usage;
    }

    private record FakeStream(List<ChatCompletionChunk> values, AtomicBoolean closed)
            implements StreamResponse<ChatCompletionChunk>
    {
        @Override
        public Stream<ChatCompletionChunk> stream() {
            return values.stream();
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
