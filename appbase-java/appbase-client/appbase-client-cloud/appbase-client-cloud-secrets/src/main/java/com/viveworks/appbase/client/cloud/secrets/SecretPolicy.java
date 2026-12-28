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

import java.time.Duration;

/**
 * Exact tenant/connection admission and a bounded maximum age for reference-only caching.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class SecretPolicy {

    private static final Duration MAX_CACHE_AGE = Duration.ofHours(1);

    private final String tenantId;
    private final String connectionId;
    private final Duration maxCacheAge;

    public SecretPolicy(final String tenantId, final String connectionId, final Duration maxCacheAge) {
        this.tenantId = SafeIdentifiers.require(tenantId, "tenantId");
        this.connectionId = SafeIdentifiers.require(connectionId, "connectionId");
        if (maxCacheAge == null || maxCacheAge.isNegative() || maxCacheAge.compareTo(MAX_CACHE_AGE) > 0) {
            throw new IllegalArgumentException("maxCacheAge must be between zero and one hour");
        }
        this.maxCacheAge = maxCacheAge;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getConnectionId() {
        return connectionId;
    }

    public Duration getMaxCacheAge() {
        return maxCacheAge;
    }

    @Override
    public String toString() {
        return "SecretPolicy[redacted]";
    }
}
