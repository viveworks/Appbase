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

package com.viveworks.appbase.stacktest.ai;

import com.google.genai.ResponseStream;
import com.google.genai.types.Candidate;
import com.google.genai.types.Content;
import com.google.genai.types.FinishReason;
import com.google.genai.types.GenerateContentConfig;
import com.google.genai.types.GenerateContentResponse;
import com.google.genai.types.GenerateContentResponseUsageMetadata;
import com.google.genai.types.Part;
import com.openai.core.http.AsyncStreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.completions.CompletionUsage;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.ai.governance.ChatTelemetryEvent;
import com.viveworks.appbase.ai.governance.DefaultChatRedactor;
import com.viveworks.appbase.ai.governance.GovernedChatModel;
import com.viveworks.appbase.client.cloud.aws.bedrock.BedrockChatModel;
import com.viveworks.appbase.client.cloud.aws.bedrock.BedrockRetryClassifier;
import com.viveworks.appbase.client.cloud.azure.openai.AzureOpenAiChatClient;
import com.viveworks.appbase.client.cloud.azure.openai.AzureOpenAiChatModel;
import com.viveworks.appbase.client.cloud.azure.openai.AzureOpenAiRetryClassifier;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.gcp.vertexai.VertexAiChatModel;
import com.viveworks.appbase.client.cloud.gcp.vertexai.VertexAiGenerativeClient;
import com.viveworks.appbase.client.cloud.gcp.vertexai.VertexAiRetryClassifier;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamResponseHandler;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.StopReason;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Standard P-008 stacktest arm for P01-E03 N05 (#3357): proves the provider-swap journey Plan AC
 * requires -- the same calling code, {@link #assertCompletesSuccessfully}, completes successfully
 * against each of the three Cloud ChatModel leaves (Bedrock, Vertex AI, Azure OpenAI) in turn,
 * through nothing but the shared {@code ChatModel} interface.
 *
 * <p>No Docker backend is applicable to these remote managed APIs (the Plan's own words): a stub
 * transport -- a small local fake of each leaf's own injected client interface, returning a
 * canned successful response -- is the local integration boundary here, the same pattern every
 * leaf's own unit tests already use. None of the three leaves can complete this journey against
 * a real provider account in this environment; that external row is explicitly NOT_MEASURED, not
 * reported green by this stacktest.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MultiCloudChatModelProviderSwapStackTest {

    @Test
    void theSameCallingCodeCompletesAcrossBedrockVertexAiAndAzureOpenAi() {
        assertCompletesSuccessfully(bedrockModel(), "amazon.nova-lite-v1:0");
        assertCompletesSuccessfully(vertexAiModel(), "gemini-2.5-flash");
        assertCompletesSuccessfully(azureOpenAiModel(), "gpt-4o");
    }

    @Test
    void governedChatModelComposesOverEachRealLeafRedactingTheRequestBeforeDelegating() {
        assertGovernedCompletionRedactsBeforeDelegating(bedrockModel(), "amazon.nova-lite-v1:0");
        assertGovernedCompletionRedactsBeforeDelegating(vertexAiModel(), "gemini-2.5-flash");
        assertGovernedCompletionRedactsBeforeDelegating(azureOpenAiModel(), "gpt-4o");
    }

    private void assertCompletesSuccessfully(final ChatModel model, final String modelId) {
        final ChatRequest request = new ChatRequest("stacktest-1", modelId,
                List.of(new ChatMessage(ChatRole.USER, "ping", Map.of())), Map.of());

        final ChatResponse response = model.complete(request).block(Duration.ofSeconds(5));

        Assertions.assertNotNull(response, "expected a successful response from " + modelId);
        Assertions.assertEquals("pong", response.message().content());
        Assertions.assertEquals(ChatRole.ASSISTANT, response.message().role());
    }

    /**
     * Wraps a real leaf's {@code ChatModel} in {@link GovernedChatModel} with a thin capturing
     * decorator in between -- proving redaction runs before the leaf itself ever sees the
     * request, and that a content-free, bounded telemetry event is recorded, for every leaf.
     */
    private void assertGovernedCompletionRedactsBeforeDelegating(final ChatModel leaf, final String modelId) {
        final AtomicReference<String> capturedRequestText = new AtomicReference<>();
        final ChatModel capturing = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return leaf.capabilities();
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                capturedRequestText.set(request.messages().get(0).content());
                return leaf.complete(request);
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return leaf.stream(request);
            }
        };

        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatModel governed = new GovernedChatModel(capturing, new DefaultChatRedactor(), events::add);

        final ChatRequest request = new ChatRequest("stacktest-governed-1", modelId,
                List.of(new ChatMessage(ChatRole.USER, "contact jane@example.com for details", Map.of())),
                Map.of());

        final ChatResponse response = governed.complete(request).block(Duration.ofSeconds(5));

        Assertions.assertNotNull(response, "expected a successful governed response from " + modelId);
        Assertions.assertEquals("pong", response.message().content());
        Assertions.assertFalse(capturedRequestText.get().contains("jane@example.com"),
                "the leaf must never see the raw PII for " + modelId);
        Assertions.assertTrue(capturedRequestText.get().contains("[REDACTED_EMAIL]"),
                "the leaf must see the redaction marker in place of the PII for " + modelId);
        Assertions.assertEquals(1, events.size());
        Assertions.assertEquals(ChatTelemetryEvent.Outcome.SUCCESS, events.get(0).outcome());
    }

    private ChatModel bedrockModel() {
        final BedrockRuntimeAsyncClient client = new BedrockRuntimeAsyncClient() {
            @Override
            public CompletableFuture<ConverseResponse> converse(final ConverseRequest request) {
                return CompletableFuture.completedFuture(ConverseResponse.builder()
                        .output(ConverseOutput.builder()
                                .message(Message.builder().content(ContentBlock.fromText("pong")).build())
                                .build())
                        .stopReason(StopReason.END_TURN)
                        .usage(software.amazon.awssdk.services.bedrockruntime.model.TokenUsage.builder()
                                .inputTokens(1).outputTokens(1).build())
                        .build());
            }

            @Override
            public CompletableFuture<Void> converseStream(final ConverseStreamRequest request,
                                                            final ConverseStreamResponseHandler handler)
            {
                throw new UnsupportedOperationException("not exercised by this journey");
            }

            @Override
            public CompletableFuture<InvokeModelResponse> invokeModel(final InvokeModelRequest request) {
                throw new UnsupportedOperationException("not exercised by this journey");
            }

            @Override
            public String serviceName() {
                return "bedrockruntime";
            }

            @Override
            public void close() {
            }
        };
        final AiCloudClientScope<BedrockRuntimeAsyncClient> scope = new AiCloudClientScope<>(
                reference -> client,
                new CloudCredentialReference(CloudProvider.AWS, "stacktest-tenant", "bedrock-default"));
        return new BedrockChatModel(scope, AiCloudCallDeadline.of(Duration.ofSeconds(5)),
                new BedrockRetryClassifier(), "amazon.nova-lite-v1:0", 500);
    }

    private ChatModel vertexAiModel() {
        final VertexAiGenerativeClient client = new VertexAiGenerativeClient() {
            @Override
            public CompletableFuture<GenerateContentResponse> generateContent(
                    final String model, final List<Content> contents, final GenerateContentConfig config)
            {
                return CompletableFuture.completedFuture(GenerateContentResponse.builder()
                        .candidates(Candidate.builder()
                                .content(Content.fromParts(Part.fromText("pong")))
                                .finishReason(new FinishReason(FinishReason.Known.STOP))
                                .build())
                        .usageMetadata(GenerateContentResponseUsageMetadata.builder()
                                .promptTokenCount(1).candidatesTokenCount(1).build())
                        .build());
            }

            @Override
            public CompletableFuture<ResponseStream<GenerateContentResponse>> generateContentStream(
                    final String model, final List<Content> contents, final GenerateContentConfig config)
            {
                throw new UnsupportedOperationException("not exercised by this journey");
            }
        };
        final AiCloudClientScope<VertexAiGenerativeClient> scope = new AiCloudClientScope<>(
                reference -> client,
                new CloudCredentialReference(CloudProvider.GCP, "stacktest-tenant", "vertexai-default"));
        return new VertexAiChatModel(scope, AiCloudCallDeadline.of(Duration.ofSeconds(5)),
                new VertexAiRetryClassifier(), "gemini-2.5-flash", 500);
    }

    private ChatModel azureOpenAiModel() {
        final AzureOpenAiChatClient client = new AzureOpenAiChatClient() {
            @Override
            public CompletableFuture<ChatCompletion> createChatCompletion(
                    final ChatCompletionCreateParams params)
            {
                return CompletableFuture.completedFuture(ChatCompletion.builder()
                        .id("stacktest-1")
                        .created(1L)
                        .model("gpt-4o")
                        .choices(List.of(ChatCompletion.Choice.builder()
                                .index(0L)
                                .finishReason(ChatCompletion.Choice.FinishReason.STOP)
                                .message(ChatCompletionMessage.builder().content("pong").build())
                                .build()))
                        .usage(CompletionUsage.builder()
                                .promptTokens(1L).completionTokens(1L).totalTokens(2L).build())
                        .build());
            }

            @Override
            public AsyncStreamResponse<ChatCompletionChunk> createChatCompletionStreaming(
                    final ChatCompletionCreateParams params)
            {
                throw new UnsupportedOperationException("not exercised by this journey");
            }
        };
        final AiCloudClientScope<AzureOpenAiChatClient> scope = new AiCloudClientScope<>(
                reference -> client,
                new CloudCredentialReference(CloudProvider.AZURE, "stacktest-tenant", "azure-openai-default"));
        return new AzureOpenAiChatModel(scope, AiCloudCallDeadline.of(Duration.ofSeconds(5)),
                new AzureOpenAiRetryClassifier(), "gpt-4o", 500);
    }
}
