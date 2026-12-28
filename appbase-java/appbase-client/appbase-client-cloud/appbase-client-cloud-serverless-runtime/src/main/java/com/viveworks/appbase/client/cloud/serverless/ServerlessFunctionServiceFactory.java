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

package com.viveworks.appbase.client.cloud.serverless;

import com.viveworks.appbase.bootstrap.client.AppbaseClientServiceFactory;
import com.viveworks.appbase.bootstrap.core.AppbaseCoreServices;
import com.viveworks.appbase.client.core.AppbaseClientCore;
import com.viveworks.appbase.core.AppbaseException;
import com.viveworks.appbase.core.service.configuration.ConfigurationService;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Real {@code appbase-bootstrap-core} selection/configuration path for one {@link
 * ServerlessFunctionLifecycle}: registers a default {@link ServerlessFunctionConfiguration} if the
 * caller has not already supplied one, then fails closed with {@link AppbaseException} if no
 * configuration can be resolved at {@link #create} time -- the bootstrap factory supplied to this
 * class's constructor is never run until selection has succeeded.
 *
 * @author Navaneeth Mysore G
 * @param <I> the provider-neutral request model
 * @param <O> the provider-neutral response model
 * @since 2.0.0
 */
public final class ServerlessFunctionServiceFactory<I, O>
        implements AppbaseClientServiceFactory<ServerlessFunctionLifecycle<I, O>>
{
    /**
     * Initialization order for this factory: well above every built-in {@link
     * com.viveworks.appbase.bootstrap.client.ClientServiceOrder} value, since this profile has no
     * dependency on any other registered client service.
     */
    public static final int INITIALIZATION_ORDER = 1000;

    private final Supplier<? extends AppbaseFunction<I, O>> functionFactory;
    private final FunctionTelemetry telemetry;

    /**
     * Creates the factory with no-op telemetry.
     *
     * @param functionFactory the one-time bootstrap factory; must not be null
     */
    public ServerlessFunctionServiceFactory(final Supplier<? extends AppbaseFunction<I, O>> functionFactory) {
        this(functionFactory, FunctionTelemetry.NOOP);
    }

    /**
     * Creates the factory.
     *
     * @param functionFactory the one-time bootstrap factory; must not be null
     * @param telemetry the telemetry implementation; {@code null} is treated as no-op
     */
    public ServerlessFunctionServiceFactory(final Supplier<? extends AppbaseFunction<I, O>> functionFactory,
                                             final FunctionTelemetry telemetry)
    {
        this.functionFactory = Objects.requireNonNull(functionFactory, "functionFactory");
        this.telemetry = telemetry == null ? FunctionTelemetry.NOOP : telemetry;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Class<ServerlessFunctionLifecycle<I, O>> serviceType() {
        return (Class<ServerlessFunctionLifecycle<I, O>>) (Class<?>) ServerlessFunctionLifecycle.class;
    }

    @Override
    public int initializationOrder() {
        return INITIALIZATION_ORDER;
    }

    @Override
    public void registerConfiguration(final AppbaseCoreServices coreServices) {
        final ConfigurationService configurationService = coreServices.getConfigurationService();
        if (configurationService.getTypedConfiguration(ServerlessFunctionConfiguration.class) == null) {
            configurationService.putTypedConfiguration(
                    ServerlessFunctionConfiguration.class, ServerlessFunctionConfiguration.builder().build());
        }
    }

    @Override
    public ServerlessFunctionLifecycle<I, O> create(final AppbaseCoreServices coreServices,
                                                      final AppbaseClientCore appbaseClientCore)
            throws AppbaseException
    {
        final ServerlessFunctionConfiguration configuration =
                coreServices.getConfigurationService().getTypedConfiguration(ServerlessFunctionConfiguration.class);
        if (configuration == null) {
            throw new AppbaseException(
                    "No ServerlessFunctionConfiguration resolved -- failing closed rather than running "
                    + "an unconfigured serverless function lifecycle");
        }
        return ServerlessFunctionLifecycle.<I, O>builder()
                .functionFactory(functionFactory)
                .telemetry(telemetry)
                .closeTimeout(configuration.getCloseTimeout())
                .build();
    }
}
