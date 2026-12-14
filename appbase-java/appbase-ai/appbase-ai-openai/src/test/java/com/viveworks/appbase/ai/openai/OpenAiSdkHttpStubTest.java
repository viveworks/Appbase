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

import com.openai.client.OpenAIClientAsync;
import com.openai.client.okhttp.OpenAIOkHttpClientAsync;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.testing.ProviderHttpStubServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.Optional;

class OpenAiSdkHttpStubTest {

    private static final int HTTP_OK = 200;
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final String MODEL = "gpt-test";
    private static final ChatRequest REQUEST = new ChatRequest("request-1", MODEL,
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    private static final TokenUsage USAGE = new TokenUsage(7, 5);

    @Test
    void translatesOfficialSdkHttpCompletionStreamAndError() {
        try (ProviderHttpStubServer stub = new ProviderHttpStubServer()) {
            final OpenAIClientAsync client = client(stub);
            try {
                stub.enqueueJson(HTTP_OK, completionJson());
                stub.enqueueEventStream(streamEvents());
                stub.enqueueJson(HTTP_UNAUTHORIZED, errorJson());
                final ChatModel model = new OpenAiChatModel(new OpenAiSdkAsyncTransport(client),
                        MODEL, 64);

                StepVerifier.create(model.complete(REQUEST))
                        .expectNext(new ChatResponse("request-1",
                                new ChatMessage(ChatRole.ASSISTANT, "hello back", Map.of()),
                                FinishReason.STOP, USAGE, Map.of()))
                        .verifyComplete();
                StepVerifier.create(model.stream(REQUEST))
                        .expectNextSequence(expectedChunks())
                        .verifyComplete();
                StepVerifier.create(model.complete(REQUEST))
                        .expectErrorSatisfies(OpenAiSdkHttpStubTest::assertAuthenticationFailure)
                        .verify();

                Assertions.assertEquals(3, stub.requests().size());
                Assertions.assertEquals("/v1/chat/completions",
                        stub.requests().getFirst().path());
                Assertions.assertTrue(stub.requests().get(1).body()
                        .contains("\"stream\":true"));
                Assertions.assertTrue(stub.requests().get(1).body()
                        .contains("\"include_usage\":true"));
            } finally {
                client.close();
            }
        }
    }

    private static OpenAIClientAsync client(final ProviderHttpStubServer stub) {
        return OpenAIOkHttpClientAsync.builder()
                .baseUrl(stub.baseUrl() + "/v1")
                .apiKey("test-key")
                .maxRetries(0)
                .build();
    }

    private static void assertAuthenticationFailure(final Throwable error) {
        final ChatProviderException failure =
                Assertions.assertInstanceOf(ChatProviderException.class, error);
        Assertions.assertEquals(ChatErrorCode.AUTHENTICATION, failure.errorCode());
        Assertions.assertFalse(failure.retryable());
        Assertions.assertFalse(failure.toString().contains("secret upstream detail"));
    }

    private static List<ChatChunk> expectedChunks() {
        return List.of(
                new ChatChunk("request-1", 0, "hello ", Optional.empty(), Optional.empty(),
                        Map.of()),
                new ChatChunk("request-1", 1, "back", Optional.empty(), Optional.empty(),
                        Map.of()),
                new ChatChunk("request-1", 2, "", Optional.of(FinishReason.STOP),
                        Optional.of(USAGE), Map.of()));
    }

    private static String completionJson() {
        return """
                {"id":"chatcmpl-test","object":"chat.completion","created":1,
                 "model":"gpt-test","choices":[{"index":0,"message":{"role":"assistant",
                 "content":"hello back"},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":7,"completion_tokens":5,"total_tokens":12}}
                """;
    }

    private static String streamEvents() {
        return String.join("\n",
                "data: {\"id\":\"chatcmpl-test\",\"object\":\"chat.completion.chunk\","
                        + "\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,"
                        + "\"delta\":{\"content\":\"hello \"},\"finish_reason\":null}]}",
                "",
                "data: {\"id\":\"chatcmpl-test\",\"object\":\"chat.completion.chunk\","
                        + "\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,"
                        + "\"delta\":{\"content\":\"back\"},\"finish_reason\":null}]}",
                "",
                "data: {\"id\":\"chatcmpl-test\",\"object\":\"chat.completion.chunk\","
                        + "\"created\":1,\"model\":\"gpt-test\",\"choices\":[{\"index\":0,"
                        + "\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{"
                        + "\"prompt_tokens\":7,\"completion_tokens\":5,\"total_tokens\":12}}",
                "",
                "data: [DONE]",
                "",
                "");
    }

    private static String errorJson() {
        return """
                {"error":{"message":"secret upstream detail","type":"authentication_error",
                "code":"invalid_api_key"}}
                """;
    }
}
