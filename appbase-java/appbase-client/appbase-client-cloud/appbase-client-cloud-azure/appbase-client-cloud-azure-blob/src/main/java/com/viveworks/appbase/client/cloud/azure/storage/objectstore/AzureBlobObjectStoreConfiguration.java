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

package com.viveworks.appbase.client.cloud.azure.storage.objectstore;

import java.net.URI;
import java.util.Objects;

/**
 * Non-secret Azure Blob selection configuration. Authentication belongs to the configured SDK
 * client injected into the leaf; this value never stores a key, token, or connection string.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AzureBlobObjectStoreConfiguration {

    private final URI endpoint;
    private final String accountName;
    private final String container;

    /**
     * Creates non-secret selection configuration for one account endpoint and container.
     *
     * @param endpoint HTTPS Blob service endpoint
     * @param accountName storage account name
     * @param container existing Blob container
     */
    public AzureBlobObjectStoreConfiguration(
            final URI endpoint, final String accountName, final String container)
    {
        this.endpoint = requireHttpsEndpoint(endpoint);
        this.accountName = requireNonBlank(accountName, "accountName");
        this.container = requireNonBlank(container, "container");
    }

    /**
     * Returns the non-secret Blob service endpoint.
     *
     * @return Blob service endpoint
     */
    public URI getEndpoint() {
        return endpoint;
    }

    /**
     * Returns the selected storage account name.
     *
     * @return account name
     */
    public String getAccountName() {
        return accountName;
    }

    /**
     * Returns the selected Blob container.
     *
     * @return container name
     */
    public String getContainer() {
        return container;
    }

    private static URI requireHttpsEndpoint(final URI value) {
        final URI checked = Objects.requireNonNull(value, "endpoint");
        if (!"https".equalsIgnoreCase(checked.getScheme()) || checked.getHost() == null ||
                checked.getUserInfo() != null || checked.getQuery() != null || checked.getFragment() != null)
        {
            throw new IllegalArgumentException("endpoint must be an absolute credential-free HTTPS URI");
        }
        return checked;
    }

    private static String requireNonBlank(final String value, final String name) {
        final String checked = Objects.requireNonNull(value, name);
        if (checked.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return checked;
    }

    @Override
    public String toString() {
        return "AzureBlobObjectStoreConfiguration{" +
                "endpoint=" + endpoint +
                ", accountName='" + accountName + '\'' +
                ", container='" + container + '\'' +
                '}';
    }
}
