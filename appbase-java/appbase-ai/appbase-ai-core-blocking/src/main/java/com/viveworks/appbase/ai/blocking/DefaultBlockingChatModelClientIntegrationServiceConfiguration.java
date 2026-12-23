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

import javax.annotation.concurrent.Immutable;
import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * Immutable settings for one blocking provider/model deployment.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@Immutable
@JsonDeserialize(builder = DefaultBlockingChatModelClientIntegrationServiceConfiguration.Builder.class)
public final class DefaultBlockingChatModelClientIntegrationServiceConfiguration
        implements BlockingChatModelClientIntegrationServiceConfiguration
{
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final String deploymentName;
    private final String provider;
    private final String model;
    private final URI endpoint;
    private final String credentialsReference;
    private final Duration requestTimeout;

    private DefaultBlockingChatModelClientIntegrationServiceConfiguration(final Builder builder) {
        deploymentName = required(builder.deploymentName, "deploymentName");
        provider = required(builder.provider, "provider");
        model = required(builder.model, "model");
        endpoint = Objects.requireNonNull(builder.endpoint, "endpoint");
        credentialsReference = required(builder.credentialsReference, "credentialsReference");
        requestTimeout = Objects.requireNonNull(builder.requestTimeout, "requestTimeout");
        if (requestTimeout.isZero() || requestTimeout.isNegative()) {
            throw new IllegalArgumentException("requestTimeout must be positive");
        }
    }

    private static String required(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    public static Builder builder() {
        return new Builder();
    }

    @Override
    public String getDeploymentName() {
        return deploymentName;
    }

    @Override
    public String getProvider() {
        return provider;
    }

    @Override
    public String getModel() {
        return model;
    }

    @Override
    public URI getEndpoint() {
        return endpoint;
    }

    @Override
    public String getCredentialsReference() {
        return credentialsReference;
    }

    @Override
    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DefaultBlockingChatModelClientIntegrationServiceConfiguration that)) {
            return false;
        }
        return deploymentName.equals(that.deploymentName) &&
                provider.equals(that.provider) && model.equals(that.model) &&
                endpoint.equals(that.endpoint) &&
                credentialsReference.equals(that.credentialsReference) &&
                requestTimeout.equals(that.requestTimeout);
    }

    @Override
    public int hashCode() {
        return Objects.hash(deploymentName, provider, model, endpoint, credentialsReference, requestTimeout);
    }

    @Override
    public String toString() {
        return "DefaultBlockingChatModelClientIntegrationServiceConfiguration{" + deploymentName + ", " +
                provider + ", " + model + ", endpoint=" + endpoint + ", credentialsReference=<redacted>, " +
                "requestTimeout=" + requestTimeout + '}';
    }

    /**
     * Builder for {@link DefaultBlockingChatModelClientIntegrationServiceConfiguration}.
     *
     * @author Navaneeth Mysore G
     * @since 2.0.0
     */
    // CheckStyle: Builder start
    @JsonPOJOBuilder(withPrefix = "")
    public static final class Builder {
        private String deploymentName;
        private String provider;
        private String model;
        private URI endpoint;
        private String credentialsReference;
        private Duration requestTimeout = DEFAULT_REQUEST_TIMEOUT;
        private Builder() {
        }

        public Builder deploymentName(final String value) {
            deploymentName = value;
            return this;
        }

        public Builder provider(final String value) {
            provider = value;
            return this;
        }

        public Builder model(final String value) {
            model = value;
            return this;
        }

        public Builder endpoint(final URI value) {
            endpoint = value;
            return this;
        }

        public Builder credentialsReference(final String value) {
            credentialsReference = value;
            return this;
        }

        public Builder requestTimeout(final Duration value) {
            requestTimeout = value;
            return this;
        }
        public DefaultBlockingChatModelClientIntegrationServiceConfiguration build() {
            return new DefaultBlockingChatModelClientIntegrationServiceConfiguration(this);
        }
    }
    // CheckStyle: Builder end
}
