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
import com.viveworks.appbase.core.AppbaseCoreFactory;
import com.viveworks.appbase.security.kms.AuthenticatedContext;
import com.viveworks.appbase.security.kms.DataKeyRequest;
import com.viveworks.appbase.security.kms.DataKeyResult;
import com.viveworks.appbase.security.kms.DecryptRequest;
import com.viveworks.appbase.security.kms.DecryptResult;
import com.viveworks.appbase.security.kms.DefaultKeyManagementServiceConfiguration;
import com.viveworks.appbase.security.kms.DestroyableSecret;
import com.viveworks.appbase.security.kms.DeterministicKmsProvider;
import com.viveworks.appbase.security.kms.EncryptRequest;
import com.viveworks.appbase.security.kms.EncryptResult;
import com.viveworks.appbase.security.kms.KeyAlias;
import com.viveworks.appbase.security.kms.KeyReference;
import com.viveworks.appbase.security.kms.KeyVersion;
import com.viveworks.appbase.security.kms.KmsAlgorithm;
import com.viveworks.appbase.security.kms.KmsCapabilities;
import com.viveworks.appbase.security.kms.KmsProvider;
import com.viveworks.appbase.security.kms.RotationRequest;
import com.viveworks.appbase.security.kms.RotationResult;
import com.viveworks.appbase.security.kms.SignRequest;
import com.viveworks.appbase.security.kms.SignatureResult;
import com.viveworks.appbase.security.kms.VerificationResult;
import com.viveworks.appbase.security.kms.VerifyRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AC9: bounded blocking isolation, reactive cancellation, and deadline propagation. */
class DefaultReactiveKeyManagementServiceTest {
    private static final KeyAlias ALIAS = KeyAlias.of("cancel-key");
    private static final EncryptRequest ENCRYPT_REQUEST = new EncryptRequest(
            KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
            "payload".getBytes(StandardCharsets.UTF_8), AuthenticatedContext.empty());

    private AppbaseCore appbaseCore;
    private DefaultReactiveKeyManagementService service;
    private Scheduler offloadScheduler;

    private static DeterministicKmsProvider seededProvider() {
        return new DeterministicKmsProvider(Map.of(ALIAS, List.of(KeyVersion.of("v1"))));
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.shutdown();
        }
        if (appbaseCore != null) {
            appbaseCore.shutdown();
        }
        if (offloadScheduler != null) {
            offloadScheduler.dispose();
        }
    }

    @Test
    void test_AC4043_2_providerCallRunsOffTheCallingThreadNeverOnIt() {
        appbaseCore = AppbaseCoreFactory.newAppbaseCore();
        offloadScheduler = Schedulers.newBoundedElastic(1, 10, "kms-offload-test");
        final AtomicReference<Thread> providerCallThread = new AtomicReference<>();
        final KmsProvider tracking = new TrackingKmsProvider(seededProvider(), providerCallThread);
        service = new DefaultReactiveKeyManagementService(
                appbaseCore, DefaultKeyManagementServiceConfiguration.builder().build(),
                () -> tracking, offloadScheduler);

        final Thread callingThread = Thread.currentThread();
        StepVerifier.create(service.encrypt(ENCRYPT_REQUEST))
                .expectNextCount(1)
                .verifyComplete();

        assertNotEquals(callingThread, providerCallThread.get());
    }

    @Test
    void test_AC4043_2_cancellingBeforeCompletionLeavesTheProviderCallToFinishUninterrupted()
            throws InterruptedException
    {
        appbaseCore = AppbaseCoreFactory.newAppbaseCore();
        offloadScheduler = Schedulers.newBoundedElastic(2, 10, "kms-cancel-test");
        final CountDownLatch providerCallStarted = new CountDownLatch(1);
        final CountDownLatch releaseProviderCall = new CountDownLatch(1);
        final AtomicBoolean interrupted = new AtomicBoolean(false);
        final AtomicBoolean finishedNaturally = new AtomicBoolean(false);
        final KmsProvider slow = new SlowEncryptProvider(
                seededProvider(), providerCallStarted, releaseProviderCall, interrupted, finishedNaturally);
        service = new DefaultReactiveKeyManagementService(
                appbaseCore, DefaultKeyManagementServiceConfiguration.builder()
                        .providerTimeoutMillis(60_000L).build(),
                () -> slow, offloadScheduler);

        final var subscription = service.encrypt(ENCRYPT_REQUEST).subscribe(result -> { }, error -> { });
        assertTrue(providerCallStarted.await(5, TimeUnit.SECONDS));
        subscription.dispose();

        releaseProviderCall.countDown();
        // Give the still-running (never-interrupted) provider call time to observe the release and finish.
        Thread.sleep(500);

        assertFalse(interrupted.get());
        assertTrue(finishedNaturally.get());
    }

    @Test
    void test_AC4043_2_timeoutFiresWithoutWaitingForTheSlowProviderCall() {
        appbaseCore = AppbaseCoreFactory.newAppbaseCore();
        offloadScheduler = Schedulers.newBoundedElastic(2, 10, "kms-timeout-test");
        final CountDownLatch providerCallStarted = new CountDownLatch(1);
        final CountDownLatch releaseProviderCall = new CountDownLatch(1);
        final KmsProvider slow = new SlowEncryptProvider(
                seededProvider(), providerCallStarted, releaseProviderCall,
                new AtomicBoolean(), new AtomicBoolean());
        service = new DefaultReactiveKeyManagementService(
                appbaseCore, DefaultKeyManagementServiceConfiguration.builder()
                        .providerTimeoutMillis(200L).build(),
                () -> slow, offloadScheduler);

        StepVerifier.create(service.encrypt(ENCRYPT_REQUEST))
                .expectError(TimeoutException.class)
                .verify(Duration.ofSeconds(5));

        releaseProviderCall.countDown();
    }

    /** Minimal delegating provider exposing a trackable surface for these tests. */
    private static class TrackingKmsProvider implements KmsProvider {
        private final KmsProvider delegate;
        private final AtomicReference<Thread> callThread;

        TrackingKmsProvider(final KmsProvider delegate, final AtomicReference<Thread> callThread) {
            this.delegate = delegate;
            this.callThread = callThread;
        }

        @Override
        public KmsCapabilities capabilities() {
            return delegate.capabilities();
        }

        @Override
        public EncryptResult encrypt(final EncryptRequest request) {
            callThread.set(Thread.currentThread());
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
    }

    /**
     * A provider whose {@code encrypt} blocks on a latch so a test can cancel or let the configured
     * timeout fire while the call is still in flight, then observe whether it was interrupted.
     */
    private static class SlowEncryptProvider extends TrackingKmsProvider {
        private final CountDownLatch callStarted;
        private final CountDownLatch release;
        private final AtomicBoolean interrupted;
        private final AtomicBoolean finishedNaturally;

        SlowEncryptProvider(
                final KmsProvider delegate,
                final CountDownLatch callStarted,
                final CountDownLatch release,
                final AtomicBoolean interrupted,
                final AtomicBoolean finishedNaturally)
        {
            super(delegate, new AtomicReference<>());
            this.callStarted = callStarted;
            this.release = release;
            this.interrupted = interrupted;
            this.finishedNaturally = finishedNaturally;
        }

        @Override
        public EncryptResult encrypt(final EncryptRequest request) {
            callStarted.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
                finishedNaturally.set(true);
            } catch (final InterruptedException e) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
            }
            return super.encrypt(request);
        }
    }
}
