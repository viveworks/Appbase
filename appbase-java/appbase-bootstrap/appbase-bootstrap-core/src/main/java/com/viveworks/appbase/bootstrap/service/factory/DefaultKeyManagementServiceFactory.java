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
import com.viveworks.appbase.security.kms.DefaultKeyManagementService;
import com.viveworks.appbase.security.kms.DefaultKeyManagementServiceConfiguration;
import com.viveworks.appbase.security.kms.KeyManagementService;
import com.viveworks.appbase.security.kms.KmsProvider;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Built-in factory for the standard/blocking {@link KeyManagementService}.
 *
 * <p>Three construction modes, the same shape as {@link DefaultAuthorizationServiceFactory}:
 * <ul>
 *   <li>Pre-built: {@link #DefaultKeyManagementServiceFactory(KeyManagementService)}</li>
 *   <li>Config-based: {@link #DefaultKeyManagementServiceFactory(DefaultKeyManagementServiceConfiguration, Supplier)}</li>
 *   <li>Default: {@link #DefaultKeyManagementServiceFactory(Supplier)} — reads configuration from
 *       {@link com.viveworks.appbase.core.service.configuration.ConfigurationService}</li>
 * </ul>
 *
 * <p>The {@code KmsProvider} supplier is always required for the config and default modes: the
 * provider leaf (AWS, GCP, Azure, ...) is cloud-specific and cannot be derived from this
 * provider-neutral configuration alone.
 *
 * <p>Initializes independently of {@link DefaultReactiveKeyManagementServiceFactory}: each owns
 * its own {@code KmsProvider} instance from its own supplier call, so neither style is built by
 * wrapping the other.
 */
public final class DefaultKeyManagementServiceFactory implements AppbaseServiceFactory<KeyManagementService> {
    /** Sorted after every built-in {@link com.viveworks.appbase.bootstrap.service.AppbaseServiceOrder} value. */
    public static final int ORDER = 1000;

    @Nullable private final KeyManagementService predefinedService;
    @Nullable private final DefaultKeyManagementServiceConfiguration config;
    @Nullable private final Supplier<KmsProvider> providerSupplier;

    /** Wraps a pre-built {@link KeyManagementService} instance. */
    public DefaultKeyManagementServiceFactory(final KeyManagementService service) {
        this.predefinedService = Objects.requireNonNull(service, "service");
        this.config = null;
        this.providerSupplier = null;
    }

    /** Creates a {@link DefaultKeyManagementService} from {@code config} and {@code providerSupplier}. */
    public DefaultKeyManagementServiceFactory(
            final DefaultKeyManagementServiceConfiguration config,
            final Supplier<KmsProvider> providerSupplier)
    {
        this.config = Objects.requireNonNull(config, "config");
        this.providerSupplier = Objects.requireNonNull(providerSupplier, "providerSupplier");
        this.predefinedService = null;
    }

    /**
     * Creates a {@link DefaultKeyManagementService} reading configuration from the
     * {@link com.viveworks.appbase.core.service.configuration.ConfigurationService}.
     *
     * @param providerSupplier supplies the cloud-specific provider leaf (must not be null)
     */
    public DefaultKeyManagementServiceFactory(final Supplier<KmsProvider> providerSupplier) {
        this.providerSupplier = Objects.requireNonNull(providerSupplier, "providerSupplier");
        this.predefinedService = null;
        this.config = null;
    }

    @Override
    public Class<KeyManagementService> serviceType() {
        return KeyManagementService.class;
    }

    @Override
    public int initializationOrder() {
        return ORDER;
    }

    @Override
    public KeyManagementService create(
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
        return new DefaultKeyManagementService(coreServices.appbaseCore(), cfg, providerSupplier);
    }
}
