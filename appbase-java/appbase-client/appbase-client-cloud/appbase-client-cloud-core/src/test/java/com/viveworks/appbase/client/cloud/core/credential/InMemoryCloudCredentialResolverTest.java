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

package com.viveworks.appbase.client.cloud.core.credential;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class InMemoryCloudCredentialResolverTest {

    @Test
    void resolvesWhatWasRegistered() {
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.GCP, "tenant", "ref");
        final InMemoryCloudCredentialResolver<String> resolver = new InMemoryCloudCredentialResolver<String>()
                .register(ref, "fake-credential-value");

        final CloudCredential<String> resolved = resolver.resolve(ref);

        Assertions.assertEquals("fake-credential-value", resolved.getValue());
        Assertions.assertEquals(ref, resolved.getReference());
    }

    @Test
    void failsClosedOnAnUnregisteredReference() {
        final InMemoryCloudCredentialResolver<String> resolver = new InMemoryCloudCredentialResolver<>();
        final CloudCredentialReference unregistered = new CloudCredentialReference(CloudProvider.AWS, "t", "r");

        Assertions.assertThrows(CloudClientException.class, () -> resolver.resolve(unregistered));
    }

    @Test
    void registerRejectsNulls() {
        final InMemoryCloudCredentialResolver<String> resolver = new InMemoryCloudCredentialResolver<>();
        final CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "t", "r");

        Assertions.assertThrows(RuntimeException.class, () -> resolver.register(null, "v"));
        Assertions.assertThrows(RuntimeException.class, () -> resolver.register(ref, null));
    }
}
