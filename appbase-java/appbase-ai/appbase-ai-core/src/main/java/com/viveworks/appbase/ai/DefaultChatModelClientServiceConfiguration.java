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
 * Jdbc/R2dbc-shaped reactive service configuration with default and keyed deployments.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@Immutable
@JsonDeserialize(builder = DefaultChatModelClientServiceConfiguration.Builder.class)
public final class DefaultChatModelClientServiceConfiguration
        extends AbstractAppbaseClientServiceConfiguration<DefaultChatModelClientServiceConfiguration.Builder>
        implements ChatModelClientServiceConfiguration
{
    private final DefaultChatModelClientIntegrationServiceConfiguration defaultConfiguration;
    private final Set<DefaultChatModelClientIntegrationServiceConfiguration> keyedConfigurations;
    private final Map<String, DefaultChatModelClientIntegrationServiceConfiguration> byDeployment;

    private DefaultChatModelClientServiceConfiguration(final Builder builder) {
        super(builder);
        defaultConfiguration = Objects.requireNonNull(builder.defaultConfiguration, "defaultConfiguration");
        keyedConfigurations = builder.keyedConfigurations == null ? Set.of() : Set.copyOf(builder.keyedConfigurations);
        final Map<String, DefaultChatModelClientIntegrationServiceConfiguration> resolved = new LinkedHashMap<>();
        resolved.put(defaultConfiguration.getDeploymentName(), defaultConfiguration);
        for (DefaultChatModelClientIntegrationServiceConfiguration configuration : keyedConfigurations) {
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
    public DefaultChatModelClientIntegrationServiceConfiguration
    getDefaultDefaultChatModelClientIntegrationServiceConfiguration()
    {
        return defaultConfiguration;
    }

    @Override
    public Set<DefaultChatModelClientIntegrationServiceConfiguration>
    getKeyedDefaultChatModelClientIntegrationServiceConfigurations()
    {
        return keyedConfigurations;
    }

    @Override
    public DefaultChatModelClientIntegrationServiceConfiguration configurationFor(
            final String deploymentName)
    {
        final DefaultChatModelClientIntegrationServiceConfiguration configuration = byDeployment.get(deploymentName);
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
        final DefaultChatModelClientServiceConfiguration that =
                (DefaultChatModelClientServiceConfiguration) other;
        return defaultConfiguration.equals(that.defaultConfiguration) &&
                keyedConfigurations.equals(that.keyedConfigurations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), defaultConfiguration, keyedConfigurations);
    }

    /**
     * Builder for {@link DefaultChatModelClientServiceConfiguration}.
     *
     * @author Navaneeth Mysore G
     * @since 2.0.0
     */
    // CheckStyle: Builder start
    @JsonPOJOBuilder(withPrefix = "")
    public static final class Builder extends AbstractAppbaseClientServiceConfiguration.Builder<Builder> {
        private DefaultChatModelClientIntegrationServiceConfiguration defaultConfiguration;
        @JsonSerialize(contentAs = DefaultChatModelClientIntegrationServiceConfiguration.class)
        @JsonDeserialize(contentAs = DefaultChatModelClientIntegrationServiceConfiguration.class)
        private Set<DefaultChatModelClientIntegrationServiceConfiguration> keyedConfigurations;
        private Builder() {
        }

        @Override
        protected Builder getThis() {
            return this;
        }
        public Builder defaultDefaultChatModelClientIntegrationServiceConfiguration(
                final DefaultChatModelClientIntegrationServiceConfiguration value) {
            defaultConfiguration = value;
            return this;
        }
        public Builder keyedDefaultChatModelClientIntegrationServiceConfigurations(
                final Set<DefaultChatModelClientIntegrationServiceConfiguration> value) {
            keyedConfigurations = value;
            return this;
        }
        public DefaultChatModelClientServiceConfiguration build() {
            return new DefaultChatModelClientServiceConfiguration(this);
        }
    }
    // CheckStyle: Builder end
}
