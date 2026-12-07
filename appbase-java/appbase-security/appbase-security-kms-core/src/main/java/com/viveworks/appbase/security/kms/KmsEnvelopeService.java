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

import reactor.core.publisher.Mono;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/** Provider-neutral authenticated envelope encryption with deterministic metadata binding. */
public final class KmsEnvelopeService {
    private static final int DATA_KEY_BYTES = 32;
    private static final int GCM_TAG_BITS = 128;
    private final KmsProvider provider;
    private final SecureRandom random;

    /** Creates an envelope service using a cryptographically strong nonce source. */
    public KmsEnvelopeService(final KmsProvider provider) {
        this(provider, new SecureRandom());
    }

    KmsEnvelopeService(final KmsProvider provider, final SecureRandom random) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.random = Objects.requireNonNull(random, "random");
    }

    /** Encrypts with a fresh data key and a randomized AES-GCM nonce. */
    public Mono<EncryptedEnvelope> encrypt(final EnvelopeEncryptRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Envelope encryption request is required"));
            }
            final KmsCapabilities capabilities = provider.capabilities();
            capabilities.requireAlgorithm(request.keyEncryptionAlgorithm());
            capabilities.requireAlgorithm(KmsAlgorithm.AES_256_GCM);
            capabilities.requireEnvelopeSize(request.plaintext().length);
            final DataKeyRequest dataKeyRequest = new DataKeyRequest(
                    request.key(), request.keyEncryptionAlgorithm(), DATA_KEY_BYTES, request.context());
            return Mono.usingWhen(provider.generateDataKey(dataKeyRequest),
                    result -> Mono.fromCallable(() -> encrypt(request, result)),
                    result -> destroy(result.plaintextKey()),
                    (result, error) -> destroy(result.plaintextKey()),
                    result -> destroy(result.plaintextKey()));
        });
    }

    /** Decrypts only when every bound header and authenticated-context value matches. */
    public Mono<DecryptResult> decrypt(final EnvelopeDecryptRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Envelope decryption request is required"));
            }
            final EncryptedEnvelope envelope = request.envelope();
            final KmsCapabilities capabilities = provider.capabilities();
            capabilities.requireAlgorithm(envelope.keyEncryptionAlgorithm());
            capabilities.requireAlgorithm(envelope.contentAlgorithm());
            if (envelope.ciphertext().length > capabilities.maxEnvelopeBytes() + GCM_TAG_BITS / 8) {
                return Mono.error(KmsException.invalidRequest("Envelope ciphertext is outside provider bounds"));
            }
            final DecryptRequest dataKeyRequest = new DecryptRequest(
                    envelope.key(), envelope.keyEncryptionAlgorithm(), envelope.encryptedDataKey(),
                    request.context());
            return Mono.usingWhen(provider.decryptDataKey(dataKeyRequest),
                    secret -> Mono.fromCallable(() -> decrypt(request, secret)),
                    KmsEnvelopeService::destroy,
                    (secret, error) -> destroy(secret),
                    KmsEnvelopeService::destroy)
                    .onErrorMap(error -> error instanceof KmsException
                                    && ((KmsException) error).code() != KmsErrorCode.INTEGRITY_FAILURE,
                            error -> KmsException.integrityFailure("Envelope authentication failed"));
        });
    }

    private EncryptedEnvelope encrypt(final EnvelopeEncryptRequest request,
                                      final DataKeyResult dataKey) {
        final byte[] keyBytes = dataKey.plaintextKey().copyBytes();
        final byte[] nonce = new byte[EncryptedEnvelope.GCM_NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            requireDataKeySize(keyBytes);
            final byte[] aad = authenticatedHeader(
                    dataKey.key(), request.keyEncryptionAlgorithm(), KmsAlgorithm.AES_256_GCM,
                    dataKey.encryptedKey(), nonce, request.context());
            final Cipher cipher = cipher(Cipher.ENCRYPT_MODE, keyBytes, nonce, aad);
            return new EncryptedEnvelope(
                    dataKey.key(), request.keyEncryptionAlgorithm(), KmsAlgorithm.AES_256_GCM,
                    dataKey.encryptedKey(), nonce, cipher.doFinal(request.plaintext()));
        } catch (GeneralSecurityException exception) {
            throw KmsException.integrityFailure("Envelope encryption failed");
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    private static DecryptResult decrypt(final EnvelopeDecryptRequest request,
                                         final DestroyableSecret secret) {
        final EncryptedEnvelope envelope = request.envelope();
        final byte[] keyBytes = secret.copyBytes();
        try {
            requireDataKeySize(keyBytes);
            final byte[] aad = authenticatedHeader(
                    envelope.key(), envelope.keyEncryptionAlgorithm(), envelope.contentAlgorithm(),
                    envelope.encryptedDataKey(), envelope.nonce(), request.context());
            final Cipher cipher = cipher(Cipher.DECRYPT_MODE, keyBytes, envelope.nonce(), aad);
            return new DecryptResult(cipher.doFinal(envelope.ciphertext()));
        } catch (GeneralSecurityException exception) {
            throw KmsException.integrityFailure("Envelope authentication failed");
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    private static Cipher cipher(final int mode, final byte[] keyBytes, final byte[] nonce,
                                 final byte[] aad) throws GeneralSecurityException {
        final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(keyBytes, "AES"),
                new GCMParameterSpec(GCM_TAG_BITS, nonce));
        cipher.updateAAD(aad);
        return cipher;
    }

    private static byte[] authenticatedHeader(final KeyReference key,
                                              final KmsAlgorithm keyEncryptionAlgorithm,
                                              final KmsAlgorithm contentAlgorithm,
                                              final byte[] encryptedDataKey,
                                              final byte[] nonce,
                                              final AuthenticatedContext context) {
        try {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            final DataOutputStream output = new DataOutputStream(bytes);
            writeString(output, key.alias().value());
            writeString(output, key.version().orElseThrow().value());
            writeString(output, keyEncryptionAlgorithm.name());
            writeString(output, contentAlgorithm.name());
            writeBytes(output, encryptedDataKey);
            writeBytes(output, nonce);
            output.writeInt(context.values().size());
            context.values().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> writeContextEntry(output, entry));
            output.flush();
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("In-memory envelope header encoding failed", exception);
        }
    }

    private static void writeContextEntry(final DataOutputStream output,
                                          final Map.Entry<String, String> entry) {
        try {
            writeString(output, entry.getKey());
            writeString(output, entry.getValue());
        } catch (IOException exception) {
            throw new IllegalStateException("In-memory context encoding failed", exception);
        }
    }

    private static void writeString(final DataOutputStream output, final String value)
            throws IOException {
        writeBytes(output, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBytes(final DataOutputStream output, final byte[] value)
            throws IOException {
        output.writeInt(value.length);
        output.write(value);
    }

    private static void requireDataKeySize(final byte[] keyBytes) {
        if (keyBytes.length != DATA_KEY_BYTES) {
            throw KmsException.integrityFailure("Provider returned an invalid data-key size");
        }
    }

    private static Mono<Void> destroy(final DestroyableSecret secret) {
        return Mono.fromRunnable(secret::close);
    }
}
