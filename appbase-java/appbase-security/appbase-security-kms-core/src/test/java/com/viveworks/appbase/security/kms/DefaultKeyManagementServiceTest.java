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

package com.viveworks.appbase.security.kms;

import com.viveworks.appbase.core.AppbaseCore;
import com.viveworks.appbase.core.AppbaseCoreFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultKeyManagementServiceTest {
    private static final KeyAlias ALIAS = KeyAlias.of("service-key");

    private AppbaseCore appbaseCore;
    private DefaultKeyManagementService service;

    @BeforeEach
    void setUp() {
        appbaseCore = AppbaseCoreFactory.newAppbaseCore();
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.shutdown();
        }
        if (appbaseCore != null) {
            appbaseCore.shutdown();
        }
    }

    @Test
    void test_AC4043_1_startRegistersInServiceRegistryAndShutdownUnregisters() {
        final ForwardingKmsProvider provider = new ForwardingKmsProvider(new DeterministicKmsProvider(
                Map.of(ALIAS, List.of(KeyVersion.of("opaque-1")))));
        service = newService(() -> provider);

        assertTrue(service.isProviderReady());
        assertSame(service, appbaseCore.getServiceRegistry()
                .getAppbaseService(KeyManagementService.class).getService());
        assertSame(service, appbaseCore.getServiceRegistry()
                .getAppbaseService(DefaultKeyManagementService.class).getService());

        service.shutdown();

        assertFalse(service.isProviderReady());
        assertEquals(1, provider.closeInvocations.get());
        assertNull(appbaseCore.getServiceRegistry().getAppbaseService(KeyManagementService.class));
        assertNull(appbaseCore.getServiceRegistry().getAppbaseService(DefaultKeyManagementService.class));
    }

    @Test
    void test_AC4043_1_encryptDecryptRotateAndEnvelopeDelegateToTheSameProvider() {
        final DeterministicKmsProvider provider = new DeterministicKmsProvider();
        service = newService(() -> provider);

        service.rotate(new RotationRequest(ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM));
        assertEquals(1, service.getRotationCount());

        final EncryptResult encrypted = service.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                "payload".getBytes(StandardCharsets.UTF_8), AuthenticatedContext.empty()));
        final DecryptResult decrypted = service.decrypt(new DecryptRequest(
                encrypted.key(), encrypted.algorithm(), encrypted.ciphertext(), AuthenticatedContext.empty()));
        assertArrayEquals("payload".getBytes(StandardCharsets.UTF_8), decrypted.plaintext());

        final EncryptedEnvelope envelope = service.encryptEnvelope(new EnvelopeEncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                "envelope-payload".getBytes(StandardCharsets.UTF_8), AuthenticatedContext.empty()));
        final DecryptResult envelopeDecrypted = service.decryptEnvelope(
                new EnvelopeDecryptRequest(envelope, AuthenticatedContext.empty()));
        assertArrayEquals("envelope-payload".getBytes(StandardCharsets.UTF_8), envelopeDecrypted.plaintext());
    }

    @Test
    void test_AC4043_1_retriesProviderFailureUpToConfiguredAttemptsThenSucceeds() {
        final AtomicInteger calls = new AtomicInteger();
        final DeterministicKmsProvider delegate = new DeterministicKmsProvider(
                Map.of(ALIAS, List.of(KeyVersion.of("opaque-1"))));
        final KmsProvider flaky = new ForwardingKmsProvider(delegate) {
            @Override
            public EncryptResult encrypt(final EncryptRequest request) {
                if (calls.incrementAndGet() <= 2) {
                    throw KmsException.providerFailure("transient", "transient detail", "corr-1");
                }
                return super.encrypt(request);
            }
        };
        service = newService(DefaultKeyManagementServiceConfiguration.builder().providerRetryAttempts(2),
                () -> flaky);

        final EncryptResult result = service.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                "payload".getBytes(StandardCharsets.UTF_8), AuthenticatedContext.empty()));

        assertEquals(3, calls.get());
        assertEquals(ALIAS, result.key().alias());
    }

    @Test
    void test_AC4043_1_exhaustingRetryAttemptsPropagatesTheProviderFailure() {
        final KmsProvider alwaysFails = new ForwardingKmsProvider(new DeterministicKmsProvider()) {
            @Override
            public EncryptResult encrypt(final EncryptRequest request) {
                throw KmsException.providerFailure("permanent", "permanent detail", "corr-2");
            }
        };
        service = newService(DefaultKeyManagementServiceConfiguration.builder().providerRetryAttempts(1),
                () -> alwaysFails);

        final KmsException error = assertThrows(KmsException.class, () -> service.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                "payload".getBytes(StandardCharsets.UTF_8), AuthenticatedContext.empty())));
        assertEquals(KmsErrorCode.PROVIDER_FAILURE, error.code());
    }

    @Test
    void test_AC4043_1_nonProviderFailureIsNeverRetried() {
        final AtomicInteger calls = new AtomicInteger();
        final KmsProvider invalidOnly = new ForwardingKmsProvider(new DeterministicKmsProvider()) {
            @Override
            public EncryptResult encrypt(final EncryptRequest request) {
                calls.incrementAndGet();
                throw KmsException.invalidRequest("always invalid");
            }
        };
        service = newService(DefaultKeyManagementServiceConfiguration.builder().providerRetryAttempts(3),
                () -> invalidOnly);

        assertThrows(KmsException.class, () -> service.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                "payload".getBytes(StandardCharsets.UTF_8), AuthenticatedContext.empty())));
        assertEquals(1, calls.get());
    }

    private DefaultKeyManagementService newService(final Supplier<KmsProvider> providerSupplier) {
        return newService(DefaultKeyManagementServiceConfiguration.builder(), providerSupplier);
    }

    private DefaultKeyManagementService newService(
            final DefaultKeyManagementServiceConfiguration.Builder configurationBuilder,
            final Supplier<KmsProvider> providerSupplier)
    {
        return new DefaultKeyManagementService(appbaseCore, configurationBuilder.build(), providerSupplier);
    }

    /** Minimal delegating base so individual tests override exactly one operation. */
    private static class ForwardingKmsProvider implements KmsProvider {
        private final KmsProvider delegate;
        private final AtomicInteger closeInvocations = new AtomicInteger();

        ForwardingKmsProvider(final KmsProvider delegate) {
            this.delegate = delegate;
        }

        @Override
        public KmsCapabilities capabilities() {
            return delegate.capabilities();
        }

        @Override
        public EncryptResult encrypt(final EncryptRequest request) {
            return delegate.encrypt(request);
        }

        @Override
        public DecryptResult decrypt(final DecryptRequest request) {
            return delegate.decrypt(request);
        }

        @Override
        public DataKeyResult generateDataKey(final DataKeyRequest request) {
            return delegate.generateDataKey(request);
        }

        @Override
        public DestroyableSecret decryptDataKey(final DecryptRequest request) {
            return delegate.decryptDataKey(request);
        }

        @Override
        public SignatureResult sign(final SignRequest request) {
            return delegate.sign(request);
        }

        @Override
        public VerificationResult verify(final VerifyRequest request) {
            return delegate.verify(request);
        }

        @Override
        public RotationResult rotate(final RotationRequest request) {
            return delegate.rotate(request);
        }

        @Override
        public List<KeyVersion> versions(final KeyAlias alias) {
            return delegate.versions(alias);
        }

        @Override
        public void close() {
            closeInvocations.incrementAndGet();
            delegate.close();
        }
    }
}
