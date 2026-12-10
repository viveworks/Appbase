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

package com.viveworks.appbase.security.kms;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import com.viveworks.appbase.core.service.configuration.AbstractAppbaseManagedServiceConfiguration;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import javax.annotation.concurrent.Immutable;
import java.util.Objects;

/**
 * Configuration shared by {@link DefaultKeyManagementService} and {@code DefaultReactiveKeyManagementService}.
 *
 * @author Claude
 * @since 1.0.0
 */
@Immutable
@JsonDeserialize(builder = DefaultKeyManagementServiceConfiguration.Builder.class)
public final class DefaultKeyManagementServiceConfiguration
        extends AbstractAppbaseManagedServiceConfiguration
        implements KeyManagementServiceConfiguration
{
    private final long providerTimeoutMillis;
    private final int providerRetryAttempts;

    private DefaultKeyManagementServiceConfiguration(final Builder builder) {
        super(builder);

        if (builder.providerTimeoutMillis < 1) {
            throw new IllegalArgumentException(
                    "providerTimeoutMillis must be positive: " + builder.providerTimeoutMillis);
        }
        if (builder.providerRetryAttempts < 0) {
            throw new IllegalArgumentException(
                    "providerRetryAttempts must not be negative: " + builder.providerRetryAttempts);
        }

        providerTimeoutMillis = builder.providerTimeoutMillis;
        providerRetryAttempts = builder.providerRetryAttempts;
    }

    /**
     * Get the builder used to build this object.
     * @return Builder for this object
     */
    public static Builder builder() {
        return new Builder();
    }

    @Override
    public long getProviderTimeoutMillis() {
        return providerTimeoutMillis;
    }

    @Override
    public int getProviderRetryAttempts() {
        return providerRetryAttempts;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }

        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        if (!super.equals(o)) {
            return false;
        }

        final DefaultKeyManagementServiceConfiguration that = (DefaultKeyManagementServiceConfiguration) o;
        return providerTimeoutMillis == that.providerTimeoutMillis &&
                providerRetryAttempts == that.providerRetryAttempts;
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), providerTimeoutMillis, providerRetryAttempts);
    }

    @Override
    public String toString() {
        return "DefaultKeyManagementServiceConfiguration{" +
                "providerTimeoutMillis=" + providerTimeoutMillis +
                ", providerRetryAttempts=" + providerRetryAttempts +
                "} " + super.toString();
    }

    /**
     * Builder for {@link DefaultKeyManagementServiceConfiguration}.
     *
     * @author Claude
     * @since 1.0.0
     */
    // CheckStyle: Builder start
    @JsonPOJOBuilder(withPrefix = "")
    @SuppressFBWarnings("FCBL_FIELD_COULD_BE_LOCAL")
    public static final class Builder extends AbstractAppbaseManagedServiceConfiguration.Builder<Builder> {
        private static final long DEFAULT_PROVIDER_TIMEOUT_MILLIS = 10_000L;
        private static final int DEFAULT_PROVIDER_RETRY_ATTEMPTS = 2;

        private long providerTimeoutMillis = DEFAULT_PROVIDER_TIMEOUT_MILLIS;
        private int providerRetryAttempts = DEFAULT_PROVIDER_RETRY_ATTEMPTS;

        private Builder() {
        }

        @Override
        protected Builder getThis() {
            return this;
        }

        public Builder providerTimeoutMillis(final long providerTimeoutMillis) {
            this.providerTimeoutMillis = providerTimeoutMillis;
            return this;
        }

        public Builder providerRetryAttempts(final int providerRetryAttempts) {
            this.providerRetryAttempts = providerRetryAttempts;
            return this;
        }

        public DefaultKeyManagementServiceConfiguration build() {
            return new DefaultKeyManagementServiceConfiguration(this);
        }
    }
    // CheckStyle: Builder end
}
