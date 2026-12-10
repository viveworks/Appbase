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
import com.viveworks.appbase.core.AppbaseException;
import com.viveworks.appbase.core.AppbaseRuntimeException;
import com.viveworks.appbase.core.service.configuration.AbstractAppbaseManagedService;
import com.viveworks.appbase.core.util.AppbaseUtil;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Standard/blocking {@link KeyManagementService}. Owns one {@link KmsProvider} leaf, retries
 * {@link KmsErrorCode#PROVIDER_FAILURE} up to {@link KeyManagementServiceConfiguration#getProviderRetryAttempts()}
 * times, and registers both {@link KeyManagementService} and this concrete class in the
 * {@code ServiceRegistry} while started.
 *
 * @author Claude
 * @since 1.0.0
 */
public class DefaultKeyManagementService
        extends AbstractAppbaseManagedService<DefaultKeyManagementServiceConfiguration>
        implements KeyManagementService, KeyManagementServiceDiagnostics
{
    private final Supplier<KmsProvider> providerSupplier;
    private final AtomicReference<KmsProvider> providerRef;
    private final AtomicReference<KmsEnvelopeService> envelopeServiceRef;
    private final AtomicLong rotationCounter;

    /** Creates a service that starts automatically if {@code configuration.isAutoStart()}. */
    public DefaultKeyManagementService(
            final AppbaseCore appbaseCore,
            final DefaultKeyManagementServiceConfiguration configuration,
            final Supplier<KmsProvider> providerSupplier)
    {
        super(appbaseCore, DefaultKeyManagementServiceConfiguration.class, configuration, true, null);

        this.providerSupplier = Objects.requireNonNull(providerSupplier, "providerSupplier");
        this.providerRef = new AtomicReference<>();
        this.envelopeServiceRef = new AtomicReference<>();
        this.rotationCounter = new AtomicLong();

        startOnCreate();
    }

    @Override
    public long getRotationCount() {
        return rotationCounter.get();
    }

    @Override
    public boolean isProviderReady() {
        return providerRef.get() != null;
    }

    @Override
    @SuppressWarnings("checkstyle:IllegalCatch")
    protected void initImpl(final DefaultKeyManagementServiceConfiguration configuration) throws AppbaseException {
        final KmsProvider provider = providerSupplier.get();
        AppbaseUtil.notNull(provider, "provider");

        providerRef.set(provider);
        envelopeServiceRef.set(new KmsEnvelopeService(provider));

        try {
            sanityCheck();
            appbaseCore.getServiceRegistry().registerAppbaseService(KeyManagementService.class, this);
            appbaseCore.getServiceRegistry().registerAppbaseService(DefaultKeyManagementService.class, this);
        } catch (final Exception failure) {
            // Partial-start cleanup: never leave a provider attached that outside callers cannot
            // reach through the registry, and never leak the leaf's native resources.
            providerRef.set(null);
            envelopeServiceRef.set(null);
            provider.close();
            throw failure;
        }
    }

    @Override
    protected void shutdownImpl() {
        appbaseCore.getServiceRegistry().unregisterAppbaseService(KeyManagementService.class);
        appbaseCore.getServiceRegistry().unregisterAppbaseService(DefaultKeyManagementService.class);

        final KmsProvider provider = providerRef.getAndSet(null);
        envelopeServiceRef.set(null);
        if (provider != null) {
            provider.close();
        }
    }

    private void sanityCheck() {
        if (providerRef.get() == null) {
            throw new AppbaseRuntimeException("providerRef must not hold a null provider after initImpl");
        }
        if (envelopeServiceRef.get() == null) {
            throw new AppbaseRuntimeException("envelopeServiceRef must not be null after initImpl");
        }
    }

    private KmsProvider provider() {
        final KmsProvider provider = providerRef.get();
        if (provider == null) {
            throw new AppbaseRuntimeException(getClass().getName() + " is not started");
        }
        return provider;
    }

    private KmsEnvelopeService envelopeService() {
        final KmsEnvelopeService envelopeService = envelopeServiceRef.get();
        if (envelopeService == null) {
            throw new AppbaseRuntimeException(getClass().getName() + " is not started");
        }
        return envelopeService;
    }

    private <T> T withRetry(final Supplier<T> operation) {
        final int attempts = getConfiguration().getProviderRetryAttempts();
        KmsException lastFailure = null;
        for (int attempt = 0; attempt <= attempts; attempt++) {
            try {
                return operation.get();
            } catch (final KmsException failure) {
                if (failure.code() != KmsErrorCode.PROVIDER_FAILURE || attempt == attempts) {
                    throw failure;
                }
                lastFailure = failure;
            }
        }
        // Unreachable: the loop above always either returns or throws.
        throw lastFailure;
    }

    @Override
    public KmsCapabilities capabilities() {
        return provider().capabilities();
    }

    @Override
    public EncryptResult encrypt(final EncryptRequest request) {
        return withRetry(() -> provider().encrypt(request));
    }

    @Override
    public DecryptResult decrypt(final DecryptRequest request) {
        return withRetry(() -> provider().decrypt(request));
    }

    @Override
    public DataKeyResult generateDataKey(final DataKeyRequest request) {
        return withRetry(() -> provider().generateDataKey(request));
    }

    @Override
    public DestroyableSecret decryptDataKey(final DecryptRequest request) {
        return withRetry(() -> provider().decryptDataKey(request));
    }

    @Override
    public SignatureResult sign(final SignRequest request) {
        return withRetry(() -> provider().sign(request));
    }

    @Override
    public VerificationResult verify(final VerifyRequest request) {
        return withRetry(() -> provider().verify(request));
    }

    @Override
    public RotationResult rotate(final RotationRequest request) {
        final RotationResult result = withRetry(() -> provider().rotate(request));
        rotationCounter.incrementAndGet();
        return result;
    }

    @Override
    public List<KeyVersion> versions(@Nullable final KeyAlias alias) {
        return withRetry(() -> provider().versions(alias));
    }

    @Override
    public EncryptedEnvelope encryptEnvelope(final EnvelopeEncryptRequest request) {
        return withRetry(() -> envelopeService().encrypt(request));
    }

    @Override
    public DecryptResult decryptEnvelope(final EnvelopeDecryptRequest request) {
        return withRetry(() -> envelopeService().decrypt(request));
    }
}
