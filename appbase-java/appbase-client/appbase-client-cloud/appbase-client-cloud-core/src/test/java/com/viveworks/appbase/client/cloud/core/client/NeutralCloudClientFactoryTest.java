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

package com.viveworks.appbase.client.cloud.core.client;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.core.testkit.CloudClientFactoryContractTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Dogfoods {@link CloudClientFactoryContractTest} against {@link NeutralCloudClientFactory},
 * proving the shared test kit actually runs and actually catches a leaking implementation (see
 * {@link #leakingFactoryFailsTheIndependenceCheck}, which invokes the contract's own assertion
 * method directly against a deliberately-leaking fixture, not a separate assertion of its own).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class NeutralCloudClientFactoryTest extends CloudClientFactoryContractTest<Object> {

    @Override
    protected CloudClientFactory<Object> factory() {
        return new NeutralCloudClientFactory<>(ref -> new Object());
    }

    @Override
    protected CloudCredentialReference referenceA() {
        return new CloudCredentialReference(CloudProvider.AWS, "tenant-a", "ref-a");
    }

    @Override
    protected CloudCredentialReference referenceB() {
        return new CloudCredentialReference(CloudProvider.AWS, "tenant-b", "ref-b");
    }

    @Test
    void leakingFactoryFailsTheIndependenceCheck() {
        final Object shared = new Object();
        final CloudClientFactory<Object> leaking = new NeutralCloudClientFactory<>(ref -> shared);

        // sanity check: the fixture actually leaks, or the assertion below proves nothing
        Assertions.assertSame(leaking.createClient(referenceA()), leaking.createClient(referenceB()));

        // M2: invoke the shared contract's own assertion method directly against the leaking
        // fixture and observe IT reject the mutation, not a separate assertion of this test's own
        Assertions.assertThrows(AssertionError.class, () -> assertClientsAreIndependent(leaking),
                "the shared CloudClientFactoryContractTest assertion itself must reject a leaking factory");
    }

    @Test
    void builderIsInvokedWithTheExactReferencePassed() {
        final CloudCredentialReference[] seen = new CloudCredentialReference[1];
        final CloudClientFactory<Object> factory = new NeutralCloudClientFactory<>(ref -> {
            seen[0] = ref;
            return new Object();
        });
        final CloudCredentialReference reference = referenceA();
        factory.createClient(reference);
        Assertions.assertSame(reference, seen[0]);
    }
}
