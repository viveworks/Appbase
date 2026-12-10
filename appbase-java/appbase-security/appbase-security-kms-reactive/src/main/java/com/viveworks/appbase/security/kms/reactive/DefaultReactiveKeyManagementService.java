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

package com.viveworks.appbase.security.kms.reactive;

import com.viveworks.appbase.core.AppbaseCore;
import com.viveworks.appbase.core.AppbaseException;
import com.viveworks.appbase.core.AppbaseRuntimeException;
import com.viveworks.appbase.core.service.configuration.AbstractAppbaseManagedService;
import com.viveworks.appbase.core.util.AppbaseUtil;
import com.viveworks.appbase.security.kms.DataKeyRequest;
import com.viveworks.appbase.security.kms.DataKeyResult;
import com.viveworks.appbase.security.kms.DecryptRequest;
import com.viveworks.appbase.security.kms.DecryptResult;
import com.viveworks.appbase.security.kms.DefaultKeyManagementServiceConfiguration;
import com.viveworks.appbase.security.kms.DestroyableSecret;
import com.viveworks.appbase.security.kms.EncryptRequest;
import com.viveworks.appbase.security.kms.EncryptResult;
import com.viveworks.appbase.security.kms.EncryptedEnvelope;
import com.viveworks.appbase.security.kms.EnvelopeDecryptRequest;
import com.viveworks.appbase.security.kms.EnvelopeEncryptRequest;
import com.viveworks.appbase.security.kms.KeyAlias;
import com.viveworks.appbase.security.kms.KeyManagementServiceDiagnostics;
import com.viveworks.appbase.security.kms.KeyVersion;
import com.viveworks.appbase.security.kms.KmsCapabilities;
import com.viveworks.appbase.security.kms.KmsEnvelopeService;
import com.viveworks.appbase.security.kms.KmsErrorCode;
import com.viveworks.appbase.security.kms.KmsException;
import com.viveworks.appbase.security.kms.KmsProvider;
import com.viveworks.appbase.security.kms.RotationRequest;
import com.viveworks.appbase.security.kms.RotationResult;
import com.viveworks.appbase.security.kms.SignRequest;
import com.viveworks.appbase.security.kms.SignatureResult;
import com.viveworks.appbase.security.kms.VerificationResult;
import com.viveworks.appbase.security.kms.VerifyRequest;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Reactive sibling of {@code DefaultKeyManagementService}. Owns its own {@link KmsProvider} leaf
 * independently — it is never implemented by wrapping the standard service — and offloads every
 * provider/crypto call onto a bounded elastic {@link Scheduler} via {@link Mono#create}, the same
 * non-interrupting pattern {@code DefaultReactiveReadBoundary} uses, so cancellation and the
 * configured timeout never reach a blocking provider SDK call as {@link Thread#interrupt()}.
 *
 * @author Claude
 * @since 1.0.0
 */
public class DefaultReactiveKeyManagementService
        extends AbstractAppbaseManagedService<DefaultKeyManagementServiceConfiguration>
        implements ReactiveKeyManagementService, KeyManagementServiceDiagnostics
{
    private final Supplier<KmsProvider> providerSupplier;
    private final Scheduler scheduler;
    private final AtomicReference<KmsProvider> providerRef;
    private final AtomicReference<KmsEnvelopeService> envelopeServiceRef;
    private final AtomicLong rotationCounter;

    /** Creates a service that starts automatically if {@code configuration.isAutoStart()}. */
    public DefaultReactiveKeyManagementService(
            final AppbaseCore appbaseCore,
            final DefaultKeyManagementServiceConfiguration configuration,
            final Supplier<KmsProvider> providerSupplier)
    {
        this(appbaseCore, configuration, providerSupplier, Schedulers.boundedElastic());
    }

    /** Creates a service offloading onto an explicit {@link Scheduler}, chiefly for tests. */
    public DefaultReactiveKeyManagementService(
            final AppbaseCore appbaseCore,
            final DefaultKeyManagementServiceConfiguration configuration,
            final Supplier<KmsProvider> providerSupplier,
            final Scheduler scheduler)
    {
        super(appbaseCore, DefaultKeyManagementServiceConfiguration.class, configuration, true, null);

        this.providerSupplier = Objects.requireNonNull(providerSupplier, "providerSupplier");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.providerRef = new AtomicReference<>();
        this.envelopeServiceRef = new AtomicReference<>();
        this.rotationCounter = new AtomicLong();

        startOnCreate();
    }

    @Override
    public boolean isProviderReady() {
        return providerRef.get() != null;
    }

    @Override
    public long getRotationCount() {
        return rotationCounter.get();
    }

    @Override
    @SuppressWarnings("checkstyle:IllegalCatch")
    protected void initImpl(final DefaultKeyManagementServiceConfiguration configuration) throws AppbaseException {
        final KmsProvider provider = providerSupplier.get();
        AppbaseUtil.notNull(provider, "provider");

        providerRef.set(provider);
        envelopeServiceRef.set(new KmsEnvelopeService(provider));

        try {
            appbaseCore.getServiceRegistry().registerAppbaseService(ReactiveKeyManagementService.class, this);
            appbaseCore.getServiceRegistry()
                    .registerAppbaseService(DefaultReactiveKeyManagementService.class, this);
        } catch (final Exception failure) {
            providerRef.set(null);
            envelopeServiceRef.set(null);
            provider.close();
            throw failure;
        }
    }

    @Override
    protected void shutdownImpl() {
        appbaseCore.getServiceRegistry().unregisterAppbaseService(ReactiveKeyManagementService.class);
        appbaseCore.getServiceRegistry().unregisterAppbaseService(DefaultReactiveKeyManagementService.class);

        final KmsProvider provider = providerRef.getAndSet(null);
        envelopeServiceRef.set(null);
        if (provider != null) {
            provider.close();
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

    /**
     * Offloads one blocking operation onto {@link #scheduler}, retrying
     * {@link KmsErrorCode#PROVIDER_FAILURE} up to the configured attempt count, and bounds the whole
     * attempt sequence with the configured provider timeout. Uses {@code Mono.create} +
     * {@code Scheduler#schedule(Runnable)}, not {@code Mono.fromCallable(...).subscribeOn(...)}: on
     * cancellation (including this timeout firing) the scheduled task is left to finish on its own,
     * never {@link Thread#interrupt()}ed, so a provider SDK call that does not tolerate interruption
     * is never put at risk.
     */
    private <T> Mono<T> offload(final Supplier<T> blockingOperation) {
        final int attempts = getConfiguration().getProviderRetryAttempts();
        final Duration timeout = Duration.ofMillis(getConfiguration().getProviderTimeoutMillis());
        return Mono.<T>create(sink -> scheduler.schedule(() -> {
            KmsException lastFailure = null;
            for (int attempt = 0; attempt <= attempts; attempt++) {
                try {
                    sink.success(blockingOperation.get());
                    return;
                } catch (final KmsException failure) {
                    if (failure.code() != KmsErrorCode.PROVIDER_FAILURE || attempt == attempts) {
                        sink.error(failure);
                        return;
                    }
                    lastFailure = failure;
                }
            }
            sink.error(lastFailure);
        })).timeout(timeout);
    }

    @Override
    public KmsCapabilities capabilities() {
        return provider().capabilities();
    }

    @Override
    public Mono<EncryptResult> encrypt(final EncryptRequest request) {
        return offload(() -> provider().encrypt(request));
    }

    @Override
    public Mono<DecryptResult> decrypt(final DecryptRequest request) {
        return offload(() -> provider().decrypt(request));
    }

    @Override
    public Mono<DataKeyResult> generateDataKey(final DataKeyRequest request) {
        return offload(() -> provider().generateDataKey(request));
    }

    @Override
    public Mono<DestroyableSecret> decryptDataKey(final DecryptRequest request) {
        return offload(() -> provider().decryptDataKey(request));
    }

    @Override
    public Mono<SignatureResult> sign(final SignRequest request) {
        return offload(() -> provider().sign(request));
    }

    @Override
    public Mono<VerificationResult> verify(final VerifyRequest request) {
        return offload(() -> provider().verify(request));
    }

    @Override
    public Mono<RotationResult> rotate(final RotationRequest request) {
        return offload(() -> provider().rotate(request)).doOnSuccess(result -> rotationCounter.incrementAndGet());
    }

    @Override
    public Flux<KeyVersion> versions(final KeyAlias alias) {
        return offload(() -> provider().versions(alias)).flatMapMany(Flux::fromIterable);
    }

    @Override
    public Mono<EncryptedEnvelope> encryptEnvelope(final EnvelopeEncryptRequest request) {
        return offload(() -> envelopeService().encrypt(request));
    }

    @Override
    public Mono<DecryptResult> decryptEnvelope(final EnvelopeDecryptRequest request) {
        return offload(() -> envelopeService().decrypt(request));
    }
}
