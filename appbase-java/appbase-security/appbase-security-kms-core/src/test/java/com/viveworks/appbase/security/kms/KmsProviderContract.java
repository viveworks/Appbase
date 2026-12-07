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

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shared behavioral contract inherited by every KMS provider leaf. */
public abstract class KmsProviderContract {
    private static final KeyAlias ALIAS = KeyAlias.of("contract-key");

    /** Returns a fresh provider for one contract test. */
    protected abstract KmsProvider createProvider();

    @Test
    void test_AC3363_1_providerSupportsReactiveRoundTripAndVersionDemand() {
        final KmsProvider provider = createProvider();
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM);

        StepVerifier.create(provider.rotate(rotation)
                        .flatMap(result -> provider.encrypt(new EncryptRequest(
                                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                                "contract-payload".getBytes(StandardCharsets.UTF_8),
                                AuthenticatedContext.empty()))))
                .assertNext(encrypted -> StepVerifier.create(provider.decrypt(new DecryptRequest(
                                encrypted.key(), encrypted.algorithm(), encrypted.ciphertext(),
                                AuthenticatedContext.empty())))
                        .assertNext(decrypted -> assertArrayEquals(
                                "contract-payload".getBytes(StandardCharsets.UTF_8),
                                decrypted.plaintext()))
                        .verifyComplete())
                .verifyComplete();

        StepVerifier.create(provider.versions(ALIAS), 0)
                .thenRequest(1)
                .assertNext(version -> assertEquals("opaque-1", version.value()))
                .verifyComplete();
    }

    @Test
    void test_AC3363_1_providerSupportsEnvelopeKeysAndSignatures() {
        final KmsProvider provider = createProvider();
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT, KeyPurpose.SIGN_VERIFY),
                KmsAlgorithm.AES_256_GCM);

        StepVerifier.create(provider.rotate(rotation)
                        .flatMap(result -> provider.generateDataKey(new DataKeyRequest(
                                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, 32,
                                AuthenticatedContext.empty()))))
                .assertNext(dataKey -> {
                    assertEquals(32, dataKey.plaintextKey().copyBytes().length);
                    assertTrue(dataKey.encryptedKey().length > 0);
                    dataKey.plaintextKey().close();
                    assertTrue(dataKey.plaintextKey().isDestroyed());
                })
                .verifyComplete();

        final KmsProvider signingProvider = createProvider();
        final byte[] message = "contract-message".getBytes(StandardCharsets.UTF_8);
        StepVerifier.create(signingProvider.rotate(rotation)
                        .flatMap(result -> signingProvider.sign(new SignRequest(
                                KeyReference.alias(ALIAS), KmsAlgorithm.RSA_PSS_SHA256,
                                message, AuthenticatedContext.empty())))
                        .flatMap(signature -> signingProvider.verify(new VerifyRequest(
                                signature.key(), signature.algorithm(), message, signature.signature(),
                                AuthenticatedContext.empty()))))
                .assertNext(result -> assertTrue(result.valid()))
                .verifyComplete();

        StepVerifier.create(signingProvider.verify(new VerifyRequest(
                        KeyReference.alias(ALIAS), KmsAlgorithm.RSA_PSS_SHA256,
                        "tampered".getBytes(StandardCharsets.UTF_8), new byte[]{1},
                        AuthenticatedContext.empty())))
                .assertNext(result -> assertFalse(result.valid()))
                .verifyComplete();
    }

    @Test
    void test_AC3363_1_providerRejectsNullInputsAsStableFailures() {
        final KmsProvider provider = createProvider();

        StepVerifier.create(provider.encrypt(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.decrypt(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.generateDataKey(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.decryptDataKey(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.sign(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.verify(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.rotate(null)).expectError(KmsException.class).verify();
        StepVerifier.create(provider.versions(null)).expectError(KmsException.class).verify();
    }

    @Test
    void test_AC3368_2_providerRejectsOversizedInputBeforeKeyResolution() {
        final KmsProvider provider = createProvider();
        final byte[] oversized = new byte[provider.capabilities().maxDirectBytes() + 1];

        StepVerifier.create(provider.encrypt(new EncryptRequest(
                        KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, oversized,
                        AuthenticatedContext.empty())))
                .expectErrorSatisfies(error -> {
                    assertTrue(error instanceof KmsException);
                    assertEquals(KmsErrorCode.INVALID_REQUEST, ((KmsException) error).code());
                })
                .verify();
    }

    @Test
    void test_AC3368_3_rotationRetainsPinnedVersionForSignatureVerification() {
        final KmsProvider provider = createProvider();
        final byte[] message = "retained-signature".getBytes(StandardCharsets.UTF_8);
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.SIGN_VERIFY), KmsAlgorithm.RSA_PSS_SHA256);

        StepVerifier.create(provider.rotate(rotation)
                        .flatMap(first -> provider.sign(new SignRequest(
                                KeyReference.alias(ALIAS), KmsAlgorithm.RSA_PSS_SHA256,
                                message, AuthenticatedContext.empty())))
                        .flatMap(signature -> provider.rotate(rotation)
                                .flatMap(second -> provider.verify(new VerifyRequest(
                                        signature.key(), signature.algorithm(), message,
                                        signature.signature(), AuthenticatedContext.empty())))))
                .assertNext(result -> assertTrue(result.valid()))
                .verifyComplete();
    }
}
