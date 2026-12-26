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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

class ObjectStoreClientFactoryTest {

    private static CloudCredentialReference reference(
            final CloudProvider provider, final String tenant)
    {
        return new CloudCredentialReference(provider, tenant, "object-store");
    }

    private static Map<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>>
            completeFactories()
    {
        final Map<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>> factories =
                new EnumMap<>(CloudProvider.class);
        for (CloudProvider provider : CloudProvider.values()) {
            factories.put(provider, ignored -> new InMemoryObjectStoreAccessor());
        }
        return factories;
    }

    @Test
    void dispatchesEachReferenceToItsExactProviderLeaf() {
        final Map<CloudProvider, CloudCredentialReference> seen = new EnumMap<>(CloudProvider.class);
        final Map<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>> factories =
                new EnumMap<>(CloudProvider.class);
        for (CloudProvider provider : CloudProvider.values()) {
            factories.put(provider, ref -> {
                seen.put(provider, ref);
                return new InMemoryObjectStoreAccessor();
            });
        }
        final ObjectStoreClientFactory factory = new ObjectStoreClientFactory(factories);

        for (CloudProvider provider : CloudProvider.values()) {
            final CloudCredentialReference expected = reference(provider, "tenant-" + provider.name());
            Assertions.assertNotNull(factory.createClient(expected));
            Assertions.assertSame(expected, seen.get(provider));
        }
    }

    @Test
    void distinctReferencesProduceIndependentAccessors() {
        final ObjectStoreClientFactory factory = new ObjectStoreClientFactory(completeFactories());

        final ObjectStoreAccessor first = factory.createClient(reference(CloudProvider.AWS, "tenant-a"));
        final ObjectStoreAccessor second = factory.createClient(reference(CloudProvider.AWS, "tenant-b"));

        Assertions.assertNotSame(first, second);
    }

    @Test
    void constructionFailsClosedWhenAnyProviderLeafIsMissing() {
        final Map<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>> factories =
                completeFactories();
        factories.remove(CloudProvider.AZURE);

        final IllegalArgumentException failure = Assertions.assertThrows(
                IllegalArgumentException.class, () -> new ObjectStoreClientFactory(factories));
        Assertions.assertTrue(failure.getMessage().contains("AZURE"));
    }

    @Test
    void createClientRejectsNullAndNullReturningLeaves() {
        final ObjectStoreClientFactory complete = new ObjectStoreClientFactory(completeFactories());
        Assertions.assertThrows(RuntimeException.class, () -> complete.createClient(null));

        final Map<CloudProvider, CloudClientFactory<? extends ObjectStoreAccessor>> factories =
                completeFactories();
        final AtomicReference<CloudCredentialReference> seen = new AtomicReference<>();
        factories.put(CloudProvider.GCP, ref -> {
            seen.set(ref);
            return null;
        });
        final ObjectStoreClientFactory nullReturning = new ObjectStoreClientFactory(factories);
        final CloudCredentialReference reference = reference(CloudProvider.GCP, "tenant-gcp");

        Assertions.assertThrows(IllegalStateException.class, () -> nullReturning.createClient(reference));
        Assertions.assertSame(reference, seen.get());
    }
}
