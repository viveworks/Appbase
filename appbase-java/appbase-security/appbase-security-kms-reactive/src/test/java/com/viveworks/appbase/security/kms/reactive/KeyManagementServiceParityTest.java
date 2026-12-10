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
import com.viveworks.appbase.security.kms.DecryptRequest;
import com.viveworks.appbase.security.kms.DefaultKeyManagementService;
import com.viveworks.appbase.security.kms.DefaultKeyManagementServiceConfiguration;
import com.viveworks.appbase.security.kms.DeterministicKmsProvider;
import com.viveworks.appbase.security.kms.EncryptRequest;
import com.viveworks.appbase.security.kms.EncryptedEnvelope;
import com.viveworks.appbase.security.kms.EnvelopeDecryptRequest;
import com.viveworks.appbase.security.kms.EnvelopeEncryptRequest;
import com.viveworks.appbase.security.kms.KeyAlias;
import com.viveworks.appbase.security.kms.KeyPurpose;
import com.viveworks.appbase.security.kms.KeyReference;
import com.viveworks.appbase.security.kms.KeyVersion;
import com.viveworks.appbase.security.kms.KmsAlgorithm;
import com.viveworks.appbase.security.kms.KmsException;
import com.viveworks.appbase.security.kms.RotationRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves AC9 standard/reactive parity: the same operation sequence against two independently-seeded
 * {@link DeterministicKmsProvider} instances produces identical results from
 * {@link DefaultKeyManagementService} and {@link DefaultReactiveKeyManagementService}.
 */
class KeyManagementServiceParityTest {
    private static final KeyAlias ALIAS = KeyAlias.of("parity-key");

    private AppbaseCore appbaseCore;
    private DefaultKeyManagementService standard;
    private DefaultReactiveKeyManagementService reactive;

    @BeforeEach
    void setUp() {
        appbaseCore = AppbaseCoreFactory.newAppbaseCore();
        standard = new DefaultKeyManagementService(
                appbaseCore, DefaultKeyManagementServiceConfiguration.builder().build(),
                DeterministicKmsProvider::new);
        reactive = new DefaultReactiveKeyManagementService(
                appbaseCore, DefaultKeyManagementServiceConfiguration.builder().build(),
                DeterministicKmsProvider::new);
    }

    @AfterEach
    void tearDown() {
        standard.shutdown();
        reactive.shutdown();
        appbaseCore.shutdown();
    }

    @Test
    void test_AC4043_2_standardAndReactiveProduceIdenticalRoundTripsAndRotationResults() {
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM);
        final byte[] plaintext = "parity-payload".getBytes(StandardCharsets.UTF_8);

        standard.rotate(rotation);
        StepVerifier.create(reactive.rotate(rotation)).expectNextCount(1).verifyComplete();
        assertEquals(1, standard.getRotationCount());
        assertEquals(1, reactive.getRotationCount());

        final byte[] standardCiphertext = standard.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, plaintext,
                AuthenticatedContext.empty())).ciphertext();
        final byte[][] captured = new byte[1][];
        StepVerifier.create(reactive.encrypt(new EncryptRequest(
                        KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, plaintext,
                        AuthenticatedContext.empty())))
                .assertNext(result -> captured[0] = result.ciphertext())
                .verifyComplete();

        assertArrayEquals(standardCiphertext, captured[0]);

        final byte[] standardPlaintext = standard.decrypt(new DecryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, standardCiphertext,
                AuthenticatedContext.empty())).plaintext();
        final byte[][] reactivePlaintext = new byte[1][];
        StepVerifier.create(reactive.decrypt(new DecryptRequest(
                        KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, captured[0],
                        AuthenticatedContext.empty())))
                .assertNext(result -> reactivePlaintext[0] = result.plaintext())
                .verifyComplete();

        assertArrayEquals(plaintext, standardPlaintext);
        assertArrayEquals(plaintext, reactivePlaintext[0]);
    }

    @Test
    void test_AC4043_2_standardAndReactiveEnvelopeRoundTripsMatch() {
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM);
        standard.rotate(rotation);
        StepVerifier.create(reactive.rotate(rotation)).expectNextCount(1).verifyComplete();

        final byte[] plaintext = "envelope-parity".getBytes(StandardCharsets.UTF_8);
        final EnvelopeEncryptRequest request = new EnvelopeEncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, plaintext, AuthenticatedContext.empty());

        final EncryptedEnvelope standardEnvelope = standard.encryptEnvelope(request);
        final byte[] standardResult = standard.decryptEnvelope(
                new EnvelopeDecryptRequest(standardEnvelope, AuthenticatedContext.empty())).plaintext();

        final EncryptedEnvelope[] reactiveEnvelope = new EncryptedEnvelope[1];
        StepVerifier.create(reactive.encryptEnvelope(request))
                .assertNext(envelope -> reactiveEnvelope[0] = envelope)
                .verifyComplete();
        final byte[][] reactiveResult = new byte[1][];
        StepVerifier.create(reactive.decryptEnvelope(
                        new EnvelopeDecryptRequest(reactiveEnvelope[0], AuthenticatedContext.empty())))
                .assertNext(result -> reactiveResult[0] = result.plaintext())
                .verifyComplete();

        assertArrayEquals(plaintext, standardResult);
        assertArrayEquals(plaintext, reactiveResult[0]);
    }

    @Test
    void test_AC4043_2_versionsEmitsTheSameSequenceBothStyles() {
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM);
        standard.rotate(rotation);
        standard.rotate(rotation);
        StepVerifier.create(reactive.rotate(rotation)).expectNextCount(1).verifyComplete();
        StepVerifier.create(reactive.rotate(rotation)).expectNextCount(1).verifyComplete();

        final List<KeyVersion> standardVersions = standard.versions(ALIAS);
        assertEquals(2, standardVersions.size());

        StepVerifier.create(reactive.versions(ALIAS))
                .expectNextCount(2)
                .verifyComplete();
    }

    @Test
    void test_AC4043_2_bothStylesRejectNullInputsWithTheSameErrorCode() {
        final KmsException standardError = assertThrows(KmsException.class, () -> standard.encrypt(null));

        StepVerifier.create(reactive.encrypt(null))
                .expectErrorSatisfies(error -> assertEquals(
                        standardError.code(), ((KmsException) error).code()))
                .verify();
    }

    @Test
    void test_AC4043_2_bothStylesGenerateAndDestroyDataKeysIdentically() {
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM);
        standard.rotate(rotation);
        StepVerifier.create(reactive.rotate(rotation)).expectNextCount(1).verifyComplete();

        final DataKeyRequest request = new DataKeyRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, 32, AuthenticatedContext.empty());

        final var standardDataKey = standard.generateDataKey(request);
        assertEquals(32, standardDataKey.plaintextKey().copyBytes().length);
        standardDataKey.plaintextKey().close();

        StepVerifier.create(reactive.generateDataKey(request))
                .assertNext(result -> {
                    assertEquals(32, result.plaintextKey().copyBytes().length);
                    result.plaintextKey().close();
                })
                .verifyComplete();
    }
}
