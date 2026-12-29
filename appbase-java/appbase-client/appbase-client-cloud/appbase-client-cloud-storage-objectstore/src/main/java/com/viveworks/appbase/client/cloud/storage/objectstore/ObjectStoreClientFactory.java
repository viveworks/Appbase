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

package com.viveworks.appbase.client.cloud.storage.objectstore;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Provider-neutral acquisition point for object-store clients. Callers supply only an opaque,
 * tenant-scoped {@link CloudCredentialReference}; this factory selects the matching AWS, GCP, or
 * Azure leaf without exposing a provider SDK type or requiring caller-code changes.
 *
 * <p>Construction fails closed unless all three provider leaves are registered. Client instances
 * are never cached here: the selected leaf factory receives the exact reference on every call and
 * remains responsible for credential resolution and independent client construction under the
 * shared {@link CloudClientFactory} contract.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ObjectStoreClientFactory implements CloudClientFactory<ObjectStoreAccessor> {

    private final Map<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>> factoriesByProvider;

    /**
     * Create a complete three-provider object-store factory.
     *
     * @param factoriesByProvider one non-null leaf factory for each {@link CloudProvider}
     */
    public ObjectStoreClientFactory(
            final Map<CloudProvider, ? extends CloudClientFactory<? extends ObjectStoreAccessor>>
                    factoriesByProvider)
    {
        AppbaseUtil.notNull(factoriesByProvider, "factoriesByProvider");
        final EnumMap<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>> copy =
                new EnumMap<>(CloudProvider.class);
        for (CloudProvider provider : CloudProvider.values()) {
            final CloudClientFactory<? extends ObjectStoreAccessor> factory = factoriesByProvider.get(provider);
            if (factory == null) {
                throw new IllegalArgumentException("factory missing for provider=" + provider);
            }
            copy.put(provider, factory);
        }
        this.factoriesByProvider = Collections.unmodifiableMap(copy);
    }

    /**
     * Select the provider leaf and create an independent client for the exact tenant reference.
     *
     * @param credentialReference opaque provider and tenant-scoped credential reference
     * @return an independently acquired object-store accessor
     */
    @Override
    public ObjectStoreAccessor createClient(final CloudCredentialReference credentialReference) {
        AppbaseUtil.notNull(credentialReference, "credentialReference");
        final ObjectStoreAccessor accessor = factoriesByProvider.get(credentialReference.getProvider())
                .createClient(credentialReference);
        if (accessor == null) {
            throw new IllegalStateException(
                    "object-store leaf factory returned null for provider=" + credentialReference.getProvider());
        }
        return accessor;
    }
}
