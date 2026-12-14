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

package com.viveworks.appbase.client.cloud.core.testkit;

import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Shared, provider-neutral contract every {@link CloudClientFactory} implementation must pass,
 * regardless of provider -- a leaf's neutral-fake implementation and its real AWS/GCP/Azure
 * implementation both extend this (Plan: "each concern starts with a neutral fake and shared
 * contract, then AWS, GCP and Azure run the identical behavioral suite"), published here as
 * this module's {@code tests} classifier jar so no leaf has to copy it.
 *
 * <p>Override {@link #clientsAreIndependent} only if a concrete {@code T} does not support
 * reference-identity comparison (rare; most provider SDK client types do).
 *
 * @author Navaneeth Mysore G
 * @param <T> the client type under test
 * @since 2.0.0
 */
public abstract class CloudClientFactoryContractTest<T> {

    /**
     * @return the factory implementation under test
     */
    protected abstract CloudClientFactory<T> factory();

    /**
     * @return a reference distinct from {@link #referenceB()}
     */
    protected abstract CloudCredentialReference referenceA();

    /**
     * @return a reference distinct from {@link #referenceA()}
     */
    protected abstract CloudCredentialReference referenceB();

    /**
     * Whether {@code a} and {@code b} (built for two different references) are independent
     * client instances. Default: reference (identity) inequality -- the literal "same mutable
     * object leaked across tenants" failure the N01 AC's "mutable SDK-client leakage" names.
     */
    protected boolean clientsAreIndependent(final T a, final T b) {
        return a != b;
    }

    @Test
    void createClientReturnsANonNullClient() {
        Assertions.assertNotNull(factory().createClient(referenceA()));
    }

    @Test
    void differentReferencesProduceIndependentClients() {
        assertClientsAreIndependent(factory());
    }

    /**
     * Exposed so a subclass's own mutation test (e.g. a deliberately-leaking fixture) can invoke
     * this exact contract assertion directly against an arbitrary {@link CloudClientFactory} and
     * observe it fail -- proving the shared contract itself rejects the mutation, not merely that
     * the subclass's own separate assertion does.
     */
    protected final void assertClientsAreIndependent(final CloudClientFactory<T> factoryUnderTest) {
        final T a = factoryUnderTest.createClient(referenceA());
        final T b = factoryUnderTest.createClient(referenceB());
        Assertions.assertTrue(clientsAreIndependent(a, b),
                "a CloudClientFactory must not leak one mutable client instance across two different " +
                        "CloudCredentialReference callers");
    }

    @Test
    void createClientFailsClosedOnANullReference() {
        Assertions.assertThrows(RuntimeException.class, () -> factory().createClient(null));
    }

    @Test
    void referenceAAndReferenceBAreActuallyDistinct() {
        Assertions.assertNotEquals(referenceA(), referenceB(),
                "test fixture bug: referenceA()/referenceB() must differ, or the independence check above proves nothing");
    }
}
