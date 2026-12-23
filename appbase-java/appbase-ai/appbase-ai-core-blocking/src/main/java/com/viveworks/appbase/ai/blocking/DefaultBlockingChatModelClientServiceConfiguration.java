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

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.viveworks.appbase.client.core.AbstractAppbaseClientServiceConfiguration;

import javax.annotation.concurrent.Immutable;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Jdbc/R2dbc-shaped blocking service configuration with default and keyed deployments.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@Immutable
@JsonDeserialize(builder = DefaultBlockingChatModelClientServiceConfiguration.Builder.class)
public final class DefaultBlockingChatModelClientServiceConfiguration
        extends AbstractAppbaseClientServiceConfiguration<DefaultBlockingChatModelClientServiceConfiguration.Builder>
        implements BlockingChatModelClientServiceConfiguration
{
    private final DefaultBlockingChatModelClientIntegrationServiceConfiguration defaultConfiguration;
    private final Set<DefaultBlockingChatModelClientIntegrationServiceConfiguration> keyedConfigurations;
    private final Map<String, DefaultBlockingChatModelClientIntegrationServiceConfiguration> byDeployment;

    private DefaultBlockingChatModelClientServiceConfiguration(final Builder builder) {
        super(builder);
        defaultConfiguration = Objects.requireNonNull(builder.defaultConfiguration, "defaultConfiguration");
        keyedConfigurations = builder.keyedConfigurations == null ? Set.of() : Set.copyOf(builder.keyedConfigurations);
        final Map<String, DefaultBlockingChatModelClientIntegrationServiceConfiguration> resolved =
                new LinkedHashMap<>();
        resolved.put(defaultConfiguration.getDeploymentName(), defaultConfiguration);
        for (DefaultBlockingChatModelClientIntegrationServiceConfiguration configuration : keyedConfigurations) {
            if (resolved.putIfAbsent(configuration.getDeploymentName(), configuration) != null) {
                throw new IllegalArgumentException("duplicate deploymentName: " + configuration.getDeploymentName());
            }
        }
        byDeployment = Map.copyOf(resolved);
    }

    public static Builder builder() {
        return new Builder();
    }

    @Override
    public DefaultBlockingChatModelClientIntegrationServiceConfiguration
    getDefaultDefaultBlockingChatModelClientIntegrationServiceConfiguration()
    {
        return defaultConfiguration;
    }

    @Override
    public Set<DefaultBlockingChatModelClientIntegrationServiceConfiguration>
    getKeyedDefaultBlockingChatModelClientIntegrationServiceConfigurations()
    {
        return keyedConfigurations;
    }

    @Override
    public DefaultBlockingChatModelClientIntegrationServiceConfiguration configurationFor(
            final String deploymentName)
    {
        final DefaultBlockingChatModelClientIntegrationServiceConfiguration configuration =
                byDeployment.get(deploymentName);
        if (configuration == null) {
            throw new IllegalArgumentException("unknown deploymentName: " + deploymentName);
        }
        return configuration;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass() || !super.equals(other)) {
            return false;
        }
        final DefaultBlockingChatModelClientServiceConfiguration that =
                (DefaultBlockingChatModelClientServiceConfiguration) other;
        return defaultConfiguration.equals(that.defaultConfiguration) &&
                keyedConfigurations.equals(that.keyedConfigurations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), defaultConfiguration, keyedConfigurations);
    }

    /**
     * Builder for {@link DefaultBlockingChatModelClientServiceConfiguration}.
     *
     * @author Navaneeth Mysore G
     * @since 2.0.0
     */
    // CheckStyle: Builder start
    @JsonPOJOBuilder(withPrefix = "")
    public static final class Builder extends AbstractAppbaseClientServiceConfiguration.Builder<Builder> {
        private DefaultBlockingChatModelClientIntegrationServiceConfiguration defaultConfiguration;
        @JsonSerialize(contentAs = DefaultBlockingChatModelClientIntegrationServiceConfiguration.class)
        @JsonDeserialize(contentAs = DefaultBlockingChatModelClientIntegrationServiceConfiguration.class)
        private Set<DefaultBlockingChatModelClientIntegrationServiceConfiguration> keyedConfigurations;
        private Builder() {
        }

        @Override
        protected Builder getThis() {
            return this;
        }
        public Builder defaultDefaultBlockingChatModelClientIntegrationServiceConfiguration(
                final DefaultBlockingChatModelClientIntegrationServiceConfiguration value) {
            defaultConfiguration = value;
            return this;
        }
        public Builder keyedDefaultBlockingChatModelClientIntegrationServiceConfigurations(
                final Set<DefaultBlockingChatModelClientIntegrationServiceConfiguration> value) {
            keyedConfigurations = value;
            return this;
        }
        public DefaultBlockingChatModelClientServiceConfiguration build() {
            return new DefaultBlockingChatModelClientServiceConfiguration(this);
        }
    }
    // CheckStyle: Builder end
}
