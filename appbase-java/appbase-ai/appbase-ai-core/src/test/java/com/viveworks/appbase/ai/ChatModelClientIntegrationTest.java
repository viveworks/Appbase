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

package com.viveworks.appbase.ai;

import com.google.inject.Guice;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChatModelClientIntegrationTest {

    @Test
    void resolvesDefaultAndKeyedDeploymentsAndRedactsCredentialReference() {
        final DefaultChatModelClientIntegrationServiceConfiguration primary = configuration(
                "primary", "model-1");
        final DefaultChatModelClientIntegrationServiceConfiguration fallback = configuration(
                "fallback", "model-2");
        final DefaultChatModelClientServiceConfiguration service =
                DefaultChatModelClientServiceConfiguration.builder()
                        .defaultDefaultChatModelClientIntegrationServiceConfiguration(primary)
                        .keyedDefaultChatModelClientIntegrationServiceConfigurations(Set.of(fallback))
                        .build();

        assertSame(primary, service.configurationFor("primary"));
        assertSame(fallback, service.configurationFor("fallback"));
        assertThrows(IllegalArgumentException.class, () -> service.configurationFor("missing"));
        assertFalse(primary.toString().contains("vault://openai/test"));
    }

    @Test
    void rejectsDuplicateDeploymentNames() {
        final DefaultChatModelClientIntegrationServiceConfiguration primary = configuration(
                "same", "model-1");
        final DefaultChatModelClientIntegrationServiceConfiguration duplicate = configuration(
                "same", "model-2");

        assertThrows(IllegalArgumentException.class, () ->
                DefaultChatModelClientServiceConfiguration.builder()
                        .defaultDefaultChatModelClientIntegrationServiceConfiguration(primary)
                        .keyedDefaultChatModelClientIntegrationServiceConfigurations(Set.of(duplicate))
                        .build());
    }

    @Test
    void lifecycleIsIdempotentAndGuiceBindsExactStyle() {
        final DefaultChatModelClientIntegrationServiceConfiguration configuration = configuration(
                "primary", "model-1");
        final AtomicInteger closes = new AtomicInteger();
        final DefaultChatModelClientIntegrationService service =
                new DefaultChatModelClientIntegrationService(
                        model("model-1"), configuration, closes::incrementAndGet);

        assertSame(service, Guice.createInjector(new ChatModelClientServiceGuiceModule(service))
                .getInstance(ChatModelClientIntegrationService.class));
        service.close();
        service.close();
        assertEquals(1, closes.get());
        assertThrows(IllegalStateException.class, service::getClient);
    }

    private DefaultChatModelClientIntegrationServiceConfiguration configuration(
            final String deployment,
            final String model)
    {
        return DefaultChatModelClientIntegrationServiceConfiguration.builder()
                .deploymentName(deployment)
                .provider("openai")
                .model(model)
                .endpoint(URI.create("https://example.invalid/v1"))
                .credentialsReference("vault://openai/test")
                .build();
    }

    private ChatModel model(final String model) {
        return new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("openai", model,
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return Mono.error(new UnsupportedOperationException());
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.error(new UnsupportedOperationException());
            }
        };
    }
}
