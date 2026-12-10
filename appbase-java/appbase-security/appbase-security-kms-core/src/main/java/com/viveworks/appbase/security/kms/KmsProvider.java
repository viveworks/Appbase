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

import java.util.List;

/**
 * Provider-neutral blocking SPI shared by managed-KMS leaves and deterministic test fixtures.
 *
 * <p>This is the one adapter seam a provider leaf implements: {@code appbase-security-kms-core}'s
 * {@code KeyManagementService} calls it directly, and {@code appbase-security-kms-reactive}'s
 * {@code ReactiveKeyManagementService} calls the same instance offloaded onto a bounded elastic
 * scheduler so unavoidable blocking provider-SDK work never runs on an event-loop thread. A leaf
 * implements this interface exactly once; neither sibling style wraps the other.
 */
public interface KmsProvider {
    /** Describes stable algorithms and payload bounds without invoking provider transport. */
    KmsCapabilities capabilities();

    /** Encrypts a provider-supported bounded payload. */
    EncryptResult encrypt(EncryptRequest request);

    /** Decrypts a provider-produced bounded ciphertext. */
    DecryptResult decrypt(DecryptRequest request);

    /** Generates a destroyable plaintext data key and encrypted copy. */
    DataKeyResult generateDataKey(DataKeyRequest request);

    /** Decrypts an envelope data key into bounded destroyable memory. */
    DestroyableSecret decryptDataKey(DecryptRequest request);

    /** Signs a bounded message with an explicitly selected algorithm. */
    SignatureResult sign(SignRequest request);

    /** Verifies a signature without converting provider failures into false. */
    VerificationResult verify(VerifyRequest request);

    /** Advances a portable alias to a new opaque provider version. */
    RotationResult rotate(RotationRequest request);

    /** Lists every known version for an alias, oldest first, in one bounded call. */
    List<KeyVersion> versions(KeyAlias alias);

    /**
     * Releases any native provider-client or rotation-worker resource this leaf owns. The default
     * implementation is a no-op for leaves, such as the deterministic test fixture, that own nothing.
     */
    default void close() {
    }
}
