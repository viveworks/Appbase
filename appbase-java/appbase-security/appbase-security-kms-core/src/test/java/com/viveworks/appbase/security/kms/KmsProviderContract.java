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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shared behavioral contract inherited by every KMS provider leaf, in both native styles. */
public abstract class KmsProviderContract {
    private static final KeyAlias ALIAS = KeyAlias.of("contract-key");

    /** Returns a fresh provider for one contract test. */
    protected abstract KmsProvider createProvider();

    @Test
    void test_AC3363_1_providerSupportsBlockingRoundTripAndVersionListing() {
        final KmsProvider provider = createProvider();
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM);

        provider.rotate(rotation);
        final EncryptResult encrypted = provider.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                "contract-payload".getBytes(StandardCharsets.UTF_8),
                AuthenticatedContext.empty()));
        final DecryptResult decrypted = provider.decrypt(new DecryptRequest(
                encrypted.key(), encrypted.algorithm(), encrypted.ciphertext(),
                AuthenticatedContext.empty()));
        assertArrayEquals("contract-payload".getBytes(StandardCharsets.UTF_8), decrypted.plaintext());

        final List<KeyVersion> versions = provider.versions(ALIAS);
        assertEquals(1, versions.size());
        assertEquals("opaque-1", versions.get(0).value());
    }

    @Test
    void test_AC3363_1_providerSupportsEnvelopeKeysAndSignatures() {
        final KmsProvider provider = createProvider();
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.ENCRYPT_DECRYPT, KeyPurpose.SIGN_VERIFY),
                KmsAlgorithm.AES_256_GCM);

        provider.rotate(rotation);
        final DataKeyResult dataKey = provider.generateDataKey(new DataKeyRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, 32,
                AuthenticatedContext.empty()));
        assertEquals(32, dataKey.plaintextKey().copyBytes().length);
        assertTrue(dataKey.encryptedKey().length > 0);
        dataKey.plaintextKey().close();
        assertTrue(dataKey.plaintextKey().isDestroyed());

        final KmsProvider signingProvider = createProvider();
        final byte[] message = "contract-message".getBytes(StandardCharsets.UTF_8);
        signingProvider.rotate(rotation);
        final SignatureResult signature = signingProvider.sign(new SignRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.RSA_PSS_SHA256,
                message, AuthenticatedContext.empty()));
        final VerificationResult result = signingProvider.verify(new VerifyRequest(
                signature.key(), signature.algorithm(), message, signature.signature(),
                AuthenticatedContext.empty()));
        assertTrue(result.valid());

        final VerificationResult tampered = signingProvider.verify(new VerifyRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.RSA_PSS_SHA256,
                "tampered".getBytes(StandardCharsets.UTF_8), new byte[]{1},
                AuthenticatedContext.empty()));
        assertFalse(tampered.valid());
    }

    @Test
    void test_AC3363_1_providerRejectsNullInputsAsStableFailures() {
        final KmsProvider provider = createProvider();

        assertThrows(KmsException.class, () -> provider.encrypt(null));
        assertThrows(KmsException.class, () -> provider.decrypt(null));
        assertThrows(KmsException.class, () -> provider.generateDataKey(null));
        assertThrows(KmsException.class, () -> provider.decryptDataKey(null));
        assertThrows(KmsException.class, () -> provider.sign(null));
        assertThrows(KmsException.class, () -> provider.verify(null));
        assertThrows(KmsException.class, () -> provider.rotate(null));
        assertThrows(KmsException.class, () -> provider.versions(null));
    }

    @Test
    void test_AC3368_2_providerRejectsOversizedInputBeforeKeyResolution() {
        final KmsProvider provider = createProvider();
        final byte[] oversized = new byte[provider.capabilities().maxDirectBytes() + 1];

        final KmsException error = assertThrows(KmsException.class, () -> provider.encrypt(new EncryptRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM, oversized,
                AuthenticatedContext.empty())));
        assertEquals(KmsErrorCode.INVALID_REQUEST, error.code());
    }

    @Test
    void test_AC3368_3_rotationRetainsPinnedVersionForSignatureVerification() {
        final KmsProvider provider = createProvider();
        final byte[] message = "retained-signature".getBytes(StandardCharsets.UTF_8);
        final RotationRequest rotation = new RotationRequest(
                ALIAS, Set.of(KeyPurpose.SIGN_VERIFY), KmsAlgorithm.RSA_PSS_SHA256);

        provider.rotate(rotation);
        final SignatureResult signature = provider.sign(new SignRequest(
                KeyReference.alias(ALIAS), KmsAlgorithm.RSA_PSS_SHA256,
                message, AuthenticatedContext.empty()));
        provider.rotate(rotation);
        final VerificationResult result = provider.verify(new VerifyRequest(
                signature.key(), signature.algorithm(), message,
                signature.signature(), AuthenticatedContext.empty()));
        assertTrue(result.valid());
    }
}
