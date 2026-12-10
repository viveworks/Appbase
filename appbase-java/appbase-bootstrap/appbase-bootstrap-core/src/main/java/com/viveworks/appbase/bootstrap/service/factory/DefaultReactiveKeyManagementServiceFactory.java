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

package com.viveworks.appbase.bootstrap.service.factory;

import com.viveworks.appbase.bootstrap.client.AppbaseClientServices;
import com.viveworks.appbase.bootstrap.core.AppbaseCoreServices;
import com.viveworks.appbase.bootstrap.service.AppbaseServiceFactory;
import com.viveworks.appbase.bootstrap.service.AppbaseServices;
import com.viveworks.appbase.core.AppbaseException;
import com.viveworks.appbase.security.kms.DefaultKeyManagementServiceConfiguration;
import com.viveworks.appbase.security.kms.KmsProvider;
import com.viveworks.appbase.security.kms.reactive.DefaultReactiveKeyManagementService;
import com.viveworks.appbase.security.kms.reactive.ReactiveKeyManagementService;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Built-in factory for the reactive {@link ReactiveKeyManagementService}, the sibling of
 * {@link DefaultKeyManagementServiceFactory}. Same three construction modes; builds its own
 * {@code KmsProvider} instance from its own supplier call rather than wrapping the standard
 * service, matching {@link DefaultReactiveKeyManagementService}'s own contract.
 */
public final class DefaultReactiveKeyManagementServiceFactory
        implements AppbaseServiceFactory<ReactiveKeyManagementService>
{
    /** Sorted alongside {@link DefaultKeyManagementServiceFactory#ORDER}; neither depends on the other. */
    public static final int ORDER = DefaultKeyManagementServiceFactory.ORDER + 1;

    @Nullable private final ReactiveKeyManagementService predefinedService;
    @Nullable private final DefaultKeyManagementServiceConfiguration config;
    @Nullable private final Supplier<KmsProvider> providerSupplier;

    /** Wraps a pre-built {@link ReactiveKeyManagementService} instance. */
    public DefaultReactiveKeyManagementServiceFactory(final ReactiveKeyManagementService service) {
        this.predefinedService = Objects.requireNonNull(service, "service");
        this.config = null;
        this.providerSupplier = null;
    }

    /** Creates a {@link DefaultReactiveKeyManagementService} from {@code config} and {@code providerSupplier}. */
    public DefaultReactiveKeyManagementServiceFactory(
            final DefaultKeyManagementServiceConfiguration config,
            final Supplier<KmsProvider> providerSupplier)
    {
        this.config = Objects.requireNonNull(config, "config");
        this.providerSupplier = Objects.requireNonNull(providerSupplier, "providerSupplier");
        this.predefinedService = null;
    }

    /**
     * Creates a {@link DefaultReactiveKeyManagementService} reading configuration from the
     * {@link com.viveworks.appbase.core.service.configuration.ConfigurationService}.
     *
     * @param providerSupplier supplies the cloud-specific provider leaf (must not be null)
     */
    public DefaultReactiveKeyManagementServiceFactory(final Supplier<KmsProvider> providerSupplier) {
        this.providerSupplier = Objects.requireNonNull(providerSupplier, "providerSupplier");
        this.predefinedService = null;
        this.config = null;
    }

    @Override
    public Class<ReactiveKeyManagementService> serviceType() {
        return ReactiveKeyManagementService.class;
    }

    @Override
    public int initializationOrder() {
        return ORDER;
    }

    @Override
    public ReactiveKeyManagementService create(
            final AppbaseCoreServices coreServices,
            final AppbaseClientServices clientServices,
            final AppbaseServices partial) throws AppbaseException
    {
        if (predefinedService != null) {
            return predefinedService;
        }
        if (config != null) {
            coreServices.getConfigurationService().putTypedConfiguration(
                    DefaultKeyManagementServiceConfiguration.class, config);
        }
        final DefaultKeyManagementServiceConfiguration cfg = coreServices.getConfigurationService()
                .getTypedConfiguration(DefaultKeyManagementServiceConfiguration.class);
        return new DefaultReactiveKeyManagementService(coreServices.appbaseCore(), cfg, providerSupplier);
    }
}
