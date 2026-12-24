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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

class AiCloudClientScopeTest {

    private final CloudCredentialReference reference =
            new CloudCredentialReference(CloudProvider.AWS, "tenant-a", "ref-1");

    @Test
    void acquireClientDelegatesToTheFactoryWithTheBoundReference() {
        final AtomicInteger calls = new AtomicInteger();
        final CloudClientFactory<String> factory = ref -> {
            calls.incrementAndGet();
            Assertions.assertEquals(reference, ref);
            return "client-for-" + ref.getReferenceId();
        };
        final AiCloudClientScope<String> scope = new AiCloudClientScope<>(factory, reference);

        Assertions.assertEquals("client-for-ref-1", scope.acquireClient());
        Assertions.assertEquals(1, calls.get());
    }

    @Test
    void acquireClientCallsTheFactoryAgainEachTime() {
        final AtomicInteger calls = new AtomicInteger();
        final CloudClientFactory<Object> factory = ref -> new Object();
        final AiCloudClientScope<Object> scope = new AiCloudClientScope<>(
                ref -> {
                    calls.incrementAndGet();
                    return factory.createClient(ref);
                },
                reference);

        final Object first = scope.acquireClient();
        final Object second = scope.acquireClient();

        Assertions.assertNotSame(first, second,
                "each acquireClient() call must get an independent instance, never a cached one");
        Assertions.assertEquals(2, calls.get());
    }

    @Test
    void referenceReturnsTheBoundReference() {
        final AiCloudClientScope<String> scope = new AiCloudClientScope<>(ref -> "x", reference);
        Assertions.assertEquals(reference, scope.reference());
    }

    @Test
    void constructorFailsClosedOnANullFactory() {
        Assertions.assertThrows(RuntimeException.class, () -> new AiCloudClientScope<>(null, reference));
    }

    @Test
    void constructorFailsClosedOnANullReference() {
        Assertions.assertThrows(RuntimeException.class, () -> new AiCloudClientScope<>(ref -> "x", null));
    }
}
