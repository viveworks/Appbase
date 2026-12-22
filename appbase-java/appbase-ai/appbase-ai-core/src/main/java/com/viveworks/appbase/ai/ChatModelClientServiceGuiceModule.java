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

import com.viveworks.appbase.core.util.di.guice.AbstractGenericGuiceModule;

import javax.inject.Provider;
import java.lang.annotation.Annotation;

/**
 * Guice wiring for the reactive integration-service tier.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ChatModelClientServiceGuiceModule
        extends AbstractGenericGuiceModule<ChatModelClientIntegrationService>
{
    public ChatModelClientServiceGuiceModule()
    {
        super(ChatModelClientIntegrationService.class, DefaultChatModelClientIntegrationService.class);
    }

    public ChatModelClientServiceGuiceModule(final Annotation qualifier)
    {
        super(ChatModelClientIntegrationService.class, DefaultChatModelClientIntegrationService.class, qualifier);
    }

    public ChatModelClientServiceGuiceModule(final String qualifier)
    {
        super(ChatModelClientIntegrationService.class, DefaultChatModelClientIntegrationService.class, qualifier);
    }

    public ChatModelClientServiceGuiceModule(final ChatModelClientIntegrationService service)
    {
        super(ChatModelClientIntegrationService.class, service);
    }

    /**
     * Binds an exact reactive service instance with an annotation qualifier.
     *
     * @param service service instance
     * @param qualifier binding qualifier
     */
    public ChatModelClientServiceGuiceModule(
            final ChatModelClientIntegrationService service, final Annotation qualifier)
    {
        super(ChatModelClientIntegrationService.class, service, qualifier);
    }

    /**
     * Binds an exact reactive service instance with a named qualifier.
     *
     * @param service service instance
     * @param qualifier binding name
     */
    public ChatModelClientServiceGuiceModule(
            final ChatModelClientIntegrationService service, final String qualifier)
    {
        super(ChatModelClientIntegrationService.class, service, qualifier);
    }

    public ChatModelClientServiceGuiceModule(
            final Provider<? extends ChatModelClientIntegrationService> provider)
    {
        super(ChatModelClientIntegrationService.class, provider);
    }

    /**
     * Binds a reactive service provider with an annotation qualifier.
     *
     * @param provider service provider
     * @param qualifier binding qualifier
     */
    public ChatModelClientServiceGuiceModule(
            final Provider<? extends ChatModelClientIntegrationService> provider,
            final Annotation qualifier)
    {
        super(ChatModelClientIntegrationService.class, provider, qualifier);
    }

    /**
     * Binds a reactive service provider with a named qualifier.
     *
     * @param provider service provider
     * @param qualifier binding name
     */
    public ChatModelClientServiceGuiceModule(
            final Provider<? extends ChatModelClientIntegrationService> provider,
            final String qualifier)
    {
        super(ChatModelClientIntegrationService.class, provider, qualifier);
    }
}
