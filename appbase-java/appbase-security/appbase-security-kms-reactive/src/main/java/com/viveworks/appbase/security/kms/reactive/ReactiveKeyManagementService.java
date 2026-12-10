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

import com.viveworks.appbase.core.service.AppbaseService;
import com.viveworks.appbase.security.kms.DataKeyRequest;
import com.viveworks.appbase.security.kms.DataKeyResult;
import com.viveworks.appbase.security.kms.DecryptRequest;
import com.viveworks.appbase.security.kms.DecryptResult;
import com.viveworks.appbase.security.kms.DestroyableSecret;
import com.viveworks.appbase.security.kms.EncryptRequest;
import com.viveworks.appbase.security.kms.EncryptResult;
import com.viveworks.appbase.security.kms.EncryptedEnvelope;
import com.viveworks.appbase.security.kms.EnvelopeDecryptRequest;
import com.viveworks.appbase.security.kms.EnvelopeEncryptRequest;
import com.viveworks.appbase.security.kms.KeyAlias;
import com.viveworks.appbase.security.kms.KeyVersion;
import com.viveworks.appbase.security.kms.KmsCapabilities;
import com.viveworks.appbase.security.kms.RotationRequest;
import com.viveworks.appbase.security.kms.RotationResult;
import com.viveworks.appbase.security.kms.SignRequest;
import com.viveworks.appbase.security.kms.SignatureResult;
import com.viveworks.appbase.security.kms.VerificationResult;
import com.viveworks.appbase.security.kms.VerifyRequest;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Provider-neutral reactive KMS sibling of {@code KeyManagementService}: the same operations,
 * models, errors, and security semantics, published as a sibling artifact over the same
 * {@code KmsProvider}. Every unavoidable blocking provider call is offloaded onto a bounded elastic
 * scheduler and is never executed on an event-loop thread; this is never implemented by calling
 * {@code .block()} on the standard service, nor is the standard service implemented in terms of this one.
 *
 * @author Claude
 * @since 1.0.0
 */
public interface ReactiveKeyManagementService extends AppbaseService {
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

    /** Emits every known version for an alias, oldest first, from one bounded provider call. */
    Flux<KeyVersion> versions(KeyAlias alias);

    /** Encrypts with a fresh data key and a randomized nonce, authenticated against its header and context. */
    Mono<EncryptedEnvelope> encryptEnvelope(EnvelopeEncryptRequest request);

    /** Decrypts only when every bound header and authenticated-context value matches. */
    Mono<DecryptResult> decryptEnvelope(EnvelopeDecryptRequest request);
}
