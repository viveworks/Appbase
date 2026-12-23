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

import com.viveworks.appbase.core.util.di.guice.AbstractGenericGuiceModule;

import javax.inject.Provider;
import java.lang.annotation.Annotation;

/**
 * Guice wiring for the blocking integration-service tier.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BlockingChatModelClientServiceGuiceModule
        extends AbstractGenericGuiceModule<BlockingChatModelClientIntegrationService>
{
    public BlockingChatModelClientServiceGuiceModule() {
        super(BlockingChatModelClientIntegrationService.class,
                DefaultBlockingChatModelClientIntegrationService.class);
    }

    public BlockingChatModelClientServiceGuiceModule(final Annotation qualifier) {
        super(BlockingChatModelClientIntegrationService.class,
                DefaultBlockingChatModelClientIntegrationService.class, qualifier);
    }

    public BlockingChatModelClientServiceGuiceModule(final String qualifier) {
        super(BlockingChatModelClientIntegrationService.class,
                DefaultBlockingChatModelClientIntegrationService.class, qualifier);
    }

    public BlockingChatModelClientServiceGuiceModule(
            final BlockingChatModelClientIntegrationService service)
    {
        super(BlockingChatModelClientIntegrationService.class, service);
    }

    /**
     * Binds an exact blocking service instance with an annotation qualifier.
     *
     * @param service service instance
     * @param qualifier binding qualifier
     */
    public BlockingChatModelClientServiceGuiceModule(
            final BlockingChatModelClientIntegrationService service, final Annotation qualifier)
    {
        super(BlockingChatModelClientIntegrationService.class, service, qualifier);
    }

    /**
     * Binds an exact blocking service instance with a named qualifier.
     *
     * @param service service instance
     * @param qualifier binding name
     */
    public BlockingChatModelClientServiceGuiceModule(
            final BlockingChatModelClientIntegrationService service, final String qualifier)
    {
        super(BlockingChatModelClientIntegrationService.class, service, qualifier);
    }

    public BlockingChatModelClientServiceGuiceModule(
            final Provider<? extends BlockingChatModelClientIntegrationService> provider)
    {
        super(BlockingChatModelClientIntegrationService.class, provider);
    }

    /**
     * Binds a blocking service provider with an annotation qualifier.
     *
     * @param provider service provider
     * @param qualifier binding qualifier
     */
    public BlockingChatModelClientServiceGuiceModule(
            final Provider<? extends BlockingChatModelClientIntegrationService> provider,
            final Annotation qualifier)
    {
        super(BlockingChatModelClientIntegrationService.class, provider, qualifier);
    }

    /**
     * Binds a blocking service provider with a named qualifier.
     *
     * @param provider service provider
     * @param qualifier binding name
     */
    public BlockingChatModelClientServiceGuiceModule(
            final Provider<? extends BlockingChatModelClientIntegrationService> provider,
            final String qualifier)
    {
        super(BlockingChatModelClientIntegrationService.class, provider, qualifier);
    }
}
