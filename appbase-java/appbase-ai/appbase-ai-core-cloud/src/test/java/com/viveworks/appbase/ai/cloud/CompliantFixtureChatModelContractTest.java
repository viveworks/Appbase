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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * This module's own proof that {@link AiCloudBoundaryContractTest} passes a leaf that genuinely
 * honors the Cloud-to-AI boundary: acquires its client only through the injected scope, bounds
 * every call with a deadline, and translates both a synchronous acquisition failure and an
 * asynchronous/mid-stream call failure.
 *
 * @author Navaneeth Mysore G
 */
class CompliantFixtureChatModelContractTest extends AiCloudBoundaryContractTest<FixtureProviderClient> {

    private static final AiCloudCallDeadline DEADLINE = AiCloudCallDeadline.of(Duration.ofMillis(50));

    @Override
    protected CloudCredentialReference reference() {
        return new CloudCredentialReference(CloudProvider.AWS, "tenant-a", "fixture-ref");
    }

    @Override
    protected ChatModel modelFor(final AiCloudClientScope<FixtureProviderClient> scope) {
        return new CompliantFixtureChatModel(scope, DEADLINE);
    }

    @Override
    protected ChatRequest sampleRequest() {
        return new ChatRequest("req-1", "fixture-model",
                List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    }

    @Override
    protected AiCloudCallDeadline deadline() {
        return DEADLINE;
    }

    @Override
    public ChatModel modelOverAnAsynchronouslyFailingCall() {
        final FixtureProviderClient client = new FixtureProviderClient() {
            @Override
            public Mono<String> complete() {
                return Mono.error(CloudClientException.forOperation(
                        "complete", reference(), new RuntimeException(PLANTED_SECRET)));
            }

            @Override
            public Flux<String> stream() {
                return Flux.error(CloudClientException.forOperation(
                        "stream", reference(), new RuntimeException(PLANTED_SECRET)));
            }
        };
        return modelFor(new AiCloudClientScope<>(credentialReference -> client, reference()));
    }

    @Override
    protected HangingCallProbe hangingCallProbe() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final FixtureProviderClient client = new FixtureProviderClient() {
            @Override
            public Mono<String> complete() {
                return Mono.<String>never().doOnCancel(() -> cancelled.set(true));
            }

            @Override
            public Flux<String> stream() {
                return Flux.<String>never().doOnCancel(() -> cancelled.set(true));
            }
        };
        final ChatModel model = modelFor(new AiCloudClientScope<>(credentialReference -> client, reference()));
        return new HangingCallProbe(model, cancelled);
    }
}
