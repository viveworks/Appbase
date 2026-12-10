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

import com.viveworks.appbase.core.service.AppbaseService;

import java.util.List;

/**
 * Provider-neutral standard/blocking KMS facade. {@link #encrypt}, {@link #decrypt},
 * {@link #generateDataKey}, {@link #decryptDataKey}, {@link #sign}, {@link #verify}, {@link #rotate},
 * {@link #versions}, {@link #encryptEnvelope}, and {@link #decryptEnvelope} cover the same operations,
 * models, errors, and security semantics as {@code ReactiveKeyManagementService}; the two are sibling
 * artifacts over one shared {@link KmsProvider} and are never implemented in terms of each other.
 *
 * @author Claude
 * @since 1.0.0
 */
public interface KeyManagementService extends AppbaseService {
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

    /** Encrypts with a fresh data key and a randomized nonce, authenticated against its header and context. */
    EncryptedEnvelope encryptEnvelope(EnvelopeEncryptRequest request);

    /** Decrypts only when every bound header and authenticated-context value matches. */
    DecryptResult decryptEnvelope(EnvelopeDecryptRequest request);
}
