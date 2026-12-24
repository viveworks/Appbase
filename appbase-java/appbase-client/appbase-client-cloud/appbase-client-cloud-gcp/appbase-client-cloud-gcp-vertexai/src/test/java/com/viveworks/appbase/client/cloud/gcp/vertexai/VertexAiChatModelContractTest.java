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

package com.viveworks.appbase.client.cloud.gcp.vertexai;

import com.google.genai.ResponseStream;
import com.google.genai.types.GenerateContentResponse;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * This leaf's proof that it honors the shared Cloud-to-AI boundary contract (Plan N05: "run the
 * identical provider contract across all three leaves" for cancel/error/secret-safety): client
 * acquisition only through the injected scope, a secret-safe
 * {@link com.viveworks.appbase.ai.ChatProviderException} for both a synchronous acquisition
 * failure and an asynchronous/mid-call failure, and the configured {@link AiCloudCallDeadline}
 * actually bounding and cancelling a call that never completes -- for both {@code complete()}
 * and {@code stream()}.
 *
 * @author Navaneeth Mysore G
 */
class VertexAiChatModelContractTest extends AiCloudBoundaryContractTest<VertexAiGenerativeClient> {

    private static final String MODEL = "gemini-2.5-flash";
    private static final AiCloudCallDeadline DEADLINE = AiCloudCallDeadline.of(Duration.ofMillis(50));

    @Override
    protected CloudCredentialReference reference() {
        return new CloudCredentialReference(CloudProvider.GCP, "tenant-1", "vertexai-default");
    }

    @Override
    protected ChatModel modelFor(final AiCloudClientScope<VertexAiGenerativeClient> scope) {
        return new VertexAiChatModel(scope, DEADLINE, new VertexAiRetryClassifier(), MODEL, 500);
    }

    @Override
    protected ChatRequest sampleRequest() {
        return new ChatRequest("req-1", MODEL,
                List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    }

    @Override
    protected AiCloudCallDeadline deadline() {
        return DEADLINE;
    }

    @Override
    public ChatModel modelOverAnAsynchronouslyFailingCall() {
        final FakeVertexAiGenerativeClient client = FakeVertexAiGenerativeClient.forGenerateContentAndStream(
                (model, contents, config) -> failedContentFuture(),
                (model, contents, config) -> failedStreamFuture());
        return modelFor(new AiCloudClientScope<>(credentialReference -> client, reference()));
    }

    @Override
    protected HangingCallProbe hangingCallProbe() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final FakeVertexAiGenerativeClient client = FakeVertexAiGenerativeClient.forGenerateContentAndStream(
                (model, contents, config) -> neverCompletingContentFuture(cancelled),
                (model, contents, config) -> neverCompletingStreamFuture(cancelled));
        final ChatModel model = modelFor(new AiCloudClientScope<>(credentialReference -> client, reference()));
        return new HangingCallProbe(model, cancelled);
    }

    private CompletableFuture<GenerateContentResponse> failedContentFuture() {
        final CompletableFuture<GenerateContentResponse> future = new CompletableFuture<>();
        future.completeExceptionally(CloudClientException.forOperation(
                "generateContent", reference(), new RuntimeException(PLANTED_SECRET)));
        return future;
    }

    private CompletableFuture<ResponseStream<GenerateContentResponse>> failedStreamFuture() {
        final CompletableFuture<ResponseStream<GenerateContentResponse>> future = new CompletableFuture<>();
        future.completeExceptionally(CloudClientException.forOperation(
                "generateContentStream", reference(), new RuntimeException(PLANTED_SECRET)));
        return future;
    }

    private CompletableFuture<GenerateContentResponse> neverCompletingContentFuture(final AtomicBoolean cancelled) {
        final CompletableFuture<GenerateContentResponse> future = new CompletableFuture<>();
        future.whenComplete((value, error) -> {
            if (future.isCancelled()) {
                cancelled.set(true);
            }
        });
        return future;
    }

    private CompletableFuture<ResponseStream<GenerateContentResponse>> neverCompletingStreamFuture(
            final AtomicBoolean cancelled)
    {
        final CompletableFuture<ResponseStream<GenerateContentResponse>> future = new CompletableFuture<>();
        future.whenComplete((value, error) -> {
            if (future.isCancelled()) {
                cancelled.set(true);
            }
        });
        return future;
    }
}
