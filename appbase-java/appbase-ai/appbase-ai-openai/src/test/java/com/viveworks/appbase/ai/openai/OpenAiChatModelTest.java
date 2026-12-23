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

import com.openai.core.http.AsyncStreamResponse;
import com.openai.core.http.Headers;
import com.openai.errors.OpenAIServiceException;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.completions.CompletionUsage;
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

class OpenAiChatModelTest {

    private static final String MODEL = "gpt-test";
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
            return model(completed(completion()), () -> new FakeStream<>(streamChunks(), true));
        }

        @Override
        public ChatModel malformed() {
            final ChatCompletion malformed = mock(ChatCompletion.class);
            when(malformed.choicesOrThrow()).thenReturn(List.of());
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
            final CompletableFuture<ChatCompletion> future = new CompletableFuture<>();
            final FakeStream<ChatCompletionChunk> stream = new FakeStream<>(List.of(), false);
            final ChatModel model = model(future, () -> stream);
            return new ProviderLeafConformance.CancellationProbe(model, future::isCancelled,
                    stream.closed::get);
        }

        private ChatModel failed(final Throwable failure) {
            return model(CompletableFuture.failedFuture(failure),
                    () -> new FakeStream<>(List.of(), true));
        }
    }

    private static OpenAiChatModel model(final CompletableFuture<ChatCompletion> completion,
                                         final Supplier<AsyncStreamResponse<ChatCompletionChunk>> stream)
    {
        return new OpenAiChatModel(new OpenAiAsyncTransport() {
            @Override
            public CompletableFuture<ChatCompletion> complete(
                    final ChatCompletionCreateParams params)
            {
                return completion;
            }

            @Override
            public AsyncStreamResponse<ChatCompletionChunk> stream(
                    final ChatCompletionCreateParams params)
            {
                return stream.get();
            }
        }, MODEL, 64);
    }

    private static CompletableFuture<ChatCompletion> completed(final ChatCompletion value) {
        return CompletableFuture.completedFuture(value);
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
        return List.of(contentChunk("hello "), contentChunk("back"), terminalChunk());
    }

    private static ChatCompletionChunk contentChunk(final String content) {
        final ChatCompletionChunk chunk = mock(ChatCompletionChunk.class);
        final ChatCompletionChunk.Choice choice = mock(ChatCompletionChunk.Choice.class);
        final ChatCompletionChunk.Choice.Delta delta = mock(ChatCompletionChunk.Choice.Delta.class);
        when(chunk.choicesOrThrow()).thenReturn(List.of(choice));
        when(choice.deltaOrThrow()).thenReturn(delta);
        when(delta.content()).thenReturn(Optional.of(content));
        when(choice.finishReason()).thenReturn(Optional.empty());
        when(chunk.usage()).thenReturn(Optional.empty());
        return chunk;
    }

    private static ChatCompletionChunk terminalChunk() {
        final ChatCompletionChunk chunk = mock(ChatCompletionChunk.class);
        final ChatCompletionChunk.Choice choice = mock(ChatCompletionChunk.Choice.class);
        final ChatCompletionChunk.Choice.Delta delta = mock(ChatCompletionChunk.Choice.Delta.class);
        when(chunk.choicesOrThrow()).thenReturn(List.of(choice));
        when(choice.deltaOrThrow()).thenReturn(delta);
        when(delta.content()).thenReturn(Optional.empty());
        when(choice.finishReason()).thenReturn(
                Optional.of(ChatCompletionChunk.Choice.FinishReason.STOP));
        final CompletionUsage usage = usage();
        when(chunk.usage()).thenReturn(Optional.of(usage));
        return chunk;
    }

    private static CompletionUsage usage() {
        final CompletionUsage usage = mock(CompletionUsage.class);
        when(usage.promptTokens()).thenReturn(Optional.of(7L));
        when(usage.completionTokens()).thenReturn(Optional.of(5L));
        return usage;
    }

    private static OpenAIServiceException serviceFailure(final int status,
                                                         final String retryAfter)
    {
        final OpenAIServiceException failure = mock(OpenAIServiceException.class);
        when(failure.statusCode()).thenReturn(status);
        final Headers.Builder headers = Headers.builder();
        if (retryAfter != null) {
            headers.put("retry-after", retryAfter);
        }
        when(failure.headers()).thenReturn(Optional.of(headers.build()));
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
