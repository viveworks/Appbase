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

import javax.inject.Inject;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Default lifecycle holder for a reactive model deployment.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class DefaultChatModelClientIntegrationService
        implements ChatModelClientIntegrationService
{
    private final ChatModel client;
    private final DefaultChatModelClientIntegrationServiceConfiguration configuration;
    private final Runnable closeAction;
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates an injected reactive integration-service lifecycle holder.
     *
     * @param client configured reactive model
     * @param configuration matching deployment configuration
     */
    @Inject
    public DefaultChatModelClientIntegrationService(
            final ChatModel client,
            final DefaultChatModelClientIntegrationServiceConfiguration configuration)
    {
        this(client, configuration, () -> {
        });
    }

    /**
     * Creates a reactive integration-service lifecycle holder with explicit cleanup.
     *
     * @param client configured reactive model
     * @param configuration matching deployment configuration
     * @param closeAction cleanup invoked at most once
     */
    public DefaultChatModelClientIntegrationService(
            final ChatModel client,
            final DefaultChatModelClientIntegrationServiceConfiguration configuration,
            final Runnable closeAction)
    {
        this.client = Objects.requireNonNull(client, "client");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.closeAction = Objects.requireNonNull(closeAction, "closeAction");
        if (!client.capabilities().provider().equals(configuration.getProvider()) ||
                !client.capabilities().model().equals(configuration.getModel()))
        {
            throw new IllegalArgumentException("client capabilities do not match configuration");
        }
    }

    @Override
    public ChatModel getClient() {
        if (closed.get()) {
            throw new IllegalStateException("integration service is closed");
        }
        return client;
    }

    @Override
    public DefaultChatModelClientIntegrationServiceConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            closeAction.run();
        }
    }
}
