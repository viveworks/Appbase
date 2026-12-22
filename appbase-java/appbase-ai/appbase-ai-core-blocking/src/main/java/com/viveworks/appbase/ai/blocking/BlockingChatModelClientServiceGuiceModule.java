/*
* Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0.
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
        extends AbstractGenericGuiceModule<BlockingChatModelClientIntegrationService> {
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
            final BlockingChatModelClientIntegrationService service) {
        super(BlockingChatModelClientIntegrationService.class, service);
    }

    /**
     * Binds an exact blocking service instance with an annotation qualifier.
     *
     * @param service service instance
     * @param qualifier binding qualifier
     */
    public BlockingChatModelClientServiceGuiceModule(
            final BlockingChatModelClientIntegrationService service, final Annotation qualifier) {
        super(BlockingChatModelClientIntegrationService.class, service, qualifier);
    }

    /**
     * Binds an exact blocking service instance with a named qualifier.
     *
     * @param service service instance
     * @param qualifier binding name
     */
    public BlockingChatModelClientServiceGuiceModule(
            final BlockingChatModelClientIntegrationService service, final String qualifier) {
        super(BlockingChatModelClientIntegrationService.class, service, qualifier);
    }
    public BlockingChatModelClientServiceGuiceModule(
            final Provider<? extends BlockingChatModelClientIntegrationService> provider) {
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
            final Annotation qualifier) {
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
            final String qualifier) {
        super(BlockingChatModelClientIntegrationService.class, provider, qualifier);
    }
}
