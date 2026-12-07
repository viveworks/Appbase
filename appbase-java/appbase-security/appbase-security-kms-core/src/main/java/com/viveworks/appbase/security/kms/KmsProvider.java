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

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Reactive provider SPI shared by managed-KMS leaves and deterministic test fixtures. */
public interface KmsProvider {
    /** Describes stable algorithms and payload bounds without invoking provider transport. */
    KmsCapabilities capabilities();

    /** Encrypts a provider-supported bounded payload. */
    Mono<EncryptResult> encrypt(EncryptRequest request);

    /** Decrypts a provider-produced bounded ciphertext. */
    Mono<DecryptResult> decrypt(DecryptRequest request);

    /** Generates a destroyable plaintext data key and encrypted copy. */
    Mono<DataKeyResult> generateDataKey(DataKeyRequest request);

    /** Decrypts an envelope data key into bounded destroyable memory. */
    Mono<DestroyableSecret> decryptDataKey(DecryptRequest request);

    /** Signs a bounded message with an explicitly selected algorithm. */
    Mono<SignatureResult> sign(SignRequest request);

    /** Verifies a signature without converting provider failures into false. */
    Mono<VerificationResult> verify(VerifyRequest request);

    /** Advances a portable alias to a new opaque provider version. */
    Mono<RotationResult> rotate(RotationRequest request);

    /** Lists versions lazily and with downstream demand. */
    Flux<KeyVersion> versions(KeyAlias alias);
}
