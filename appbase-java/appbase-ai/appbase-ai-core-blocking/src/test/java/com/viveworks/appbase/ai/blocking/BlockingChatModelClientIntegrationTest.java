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

package com.viveworks.appbase.ai.blocking;

import com.google.inject.Guice;
import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BlockingChatModelClientIntegrationTest {

    @Test
    void resolvesDefaultAndKeyedDeploymentsAndRedactsCredentialReference() {
        final DefaultBlockingChatModelClientIntegrationServiceConfiguration primary = configuration(
                "primary", "model-1");
        final DefaultBlockingChatModelClientIntegrationServiceConfiguration fallback = configuration(
                "fallback", "model-2");
        final DefaultBlockingChatModelClientServiceConfiguration service =
                DefaultBlockingChatModelClientServiceConfiguration.builder()
                        .defaultDefaultBlockingChatModelClientIntegrationServiceConfiguration(primary)
                        .keyedDefaultBlockingChatModelClientIntegrationServiceConfigurations(Set.of(fallback))
                        .build();

        assertSame(primary, service.configurationFor("primary"));
        assertSame(fallback, service.configurationFor("fallback"));
        assertThrows(IllegalArgumentException.class, () -> service.configurationFor("missing"));
        assertFalse(primary.toString().contains("vault://openai/test"));
    }

    @Test
    void rejectsDuplicateDeploymentNames() {
        final DefaultBlockingChatModelClientIntegrationServiceConfiguration primary = configuration(
                "same", "model-1");
        final DefaultBlockingChatModelClientIntegrationServiceConfiguration duplicate = configuration(
                "same", "model-2");

        assertThrows(IllegalArgumentException.class, () ->
                DefaultBlockingChatModelClientServiceConfiguration.builder()
                        .defaultDefaultBlockingChatModelClientIntegrationServiceConfiguration(primary)
                        .keyedDefaultBlockingChatModelClientIntegrationServiceConfigurations(Set.of(duplicate))
                        .build());
    }

    @Test
    void lifecycleIsIdempotentAndGuiceBindsExactStyle() {
        final DefaultBlockingChatModelClientIntegrationServiceConfiguration configuration = configuration(
                "primary", "model-1");
        final AtomicInteger closes = new AtomicInteger();
        final DefaultBlockingChatModelClientIntegrationService service =
                new DefaultBlockingChatModelClientIntegrationService(
                        model("model-1"), configuration, closes::incrementAndGet);

        assertSame(service,
                Guice.createInjector(new BlockingChatModelClientServiceGuiceModule(service))
                        .getInstance(BlockingChatModelClientIntegrationService.class));
        service.close();
        service.close();
        assertEquals(1, closes.get());
        assertThrows(IllegalStateException.class, service::getClient);
    }

    private DefaultBlockingChatModelClientIntegrationServiceConfiguration configuration(
            final String deployment,
            final String model)
    {
        return DefaultBlockingChatModelClientIntegrationServiceConfiguration.builder()
                .deploymentName(deployment)
                .provider("openai")
                .model(model)
                .endpoint(URI.create("https://example.invalid/v1"))
                .credentialsReference("vault://openai/test")
                .build();
    }

    private BlockingChatModel model(final String model) {
        return new BlockingChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return new ChatModelCapabilities("openai", model,
                        Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
            }

            @Override
            public ChatResponse complete(final ChatRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Stream<ChatChunk> stream(final ChatRequest request) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
