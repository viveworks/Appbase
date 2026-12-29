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

package com.viveworks.appbase.client.cloud.secrets;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.util.Objects;

/**
 * A provider-neutral, tenant-scoped secret name. It contains no provider URI or value.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class SecretLocator {

    private final String tenantId;
    private final String connectionId;
    private final String secretId;

    public SecretLocator(final String tenantId, final String connectionId, final String secretId) {
        this.tenantId = SafeIdentifiers.require(tenantId, "tenantId");
        this.connectionId = SafeIdentifiers.require(connectionId, "connectionId");
        this.secretId = SafeIdentifiers.require(secretId, "secretId");
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getConnectionId() {
        return connectionId;
    }

    public String getSecretId() {
        return secretId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SecretLocator)) {
            return false;
        }
        final SecretLocator that = (SecretLocator) other;
        return tenantId.equals(that.tenantId) && connectionId.equals(that.connectionId) &&
                secretId.equals(that.secretId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tenantId, connectionId, secretId);
    }

    @Override
    public String toString() {
        return "SecretLocator[redacted]";
    }
}
