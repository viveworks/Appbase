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

import com.viveworks.appbase.core.service.AppbaseConfiguration;

import java.time.Duration;
import java.util.Objects;

/**
 * {@code appbase-bootstrap-core} configuration for {@link ServerlessFunctionServiceFactory}:
 * currently just the {@link #getCloseTimeout() close bound}, resolved through the real
 * {@code ConfigurationService} selection path instead of a hardcoded constant.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ServerlessFunctionConfiguration implements AppbaseConfiguration {

    private static final int DEFAULT_CLOSE_TIMEOUT_SECONDS = 10;

    private final Duration closeTimeout;

    private ServerlessFunctionConfiguration(final Builder builder) {
        this.closeTimeout = builder.closeTimeout;
    }

    /**
     * Returns a new builder, defaulted to a 10-second close bound.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the bound {@link ServerlessFunctionLifecycle#close()} applies.
     *
     * @return the close bound; always positive
     */
    public Duration getCloseTimeout() {
        return closeTimeout;
    }

    /**
     * Builder for {@link ServerlessFunctionConfiguration}; fails closed on an invalid bound.
     *
     * @author Navaneeth Mysore G
     * @since 2.0.0
     */
    public static final class Builder {

        private Duration closeTimeout = Duration.ofSeconds(DEFAULT_CLOSE_TIMEOUT_SECONDS);

        private Builder() {
        }

        /**
         * Overrides the default close bound.
         *
         * @param closeTimeout the close bound; must be positive
         * @return this builder
         */
        public Builder closeTimeout(final Duration closeTimeout) {
            this.closeTimeout = closeTimeout;
            return this;
        }

        /**
         * Builds the configuration.
         *
         * @return the new configuration
         * @throws NullPointerException if no close bound is set
         * @throws IllegalArgumentException if the close bound is not positive
         */
        public ServerlessFunctionConfiguration build() {
            Objects.requireNonNull(closeTimeout, "closeTimeout");
            if (closeTimeout.isNegative() || closeTimeout.isZero()) {
                throw new IllegalArgumentException(
                        "closeTimeout must be positive, was " + closeTimeout + " -- failing closed");
            }
            return new ServerlessFunctionConfiguration(this);
        }
    }
}
