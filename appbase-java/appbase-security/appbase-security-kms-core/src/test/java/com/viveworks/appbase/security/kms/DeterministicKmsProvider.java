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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Deterministic, non-production provider used by the shared conformance suite. */
public final class DeterministicKmsProvider implements KmsProvider {
    private final Map<KeyAlias, List<KeyVersion>> versions = new ConcurrentHashMap<>();
    private final AtomicLong versionSequence = new AtomicLong();

    /** Creates an empty deterministic provider. */
    public DeterministicKmsProvider() {
    }

    /** Creates a provider seeded with portable aliases and opaque versions. */
    public DeterministicKmsProvider(final Map<KeyAlias, List<KeyVersion>> seed) {
        seed.forEach((alias, entries) -> versions.put(alias, new ArrayList<>(entries)));
    }

    @Override
    public Mono<EncryptResult> encrypt(final EncryptRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Encryption request is required"));
            }
            final KeyReference resolved = resolve(request.key());
            return Mono.just(new EncryptResult(
                    resolved, request.algorithm(), transform(request.plaintext(), resolved, request.context())));
        });
    }

    @Override
    public Mono<DecryptResult> decrypt(final DecryptRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Decryption request is required"));
            }
            final KeyReference resolved = resolve(request.key());
            return Mono.just(new DecryptResult(
                    transform(request.ciphertext(), resolved, request.context())));
        });
    }

    @Override
    public Mono<DataKeyResult> generateDataKey(final DataKeyRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Data-key request is required"));
            }
            final KeyReference resolved = resolve(request.key());
            final byte[] plaintext = expand(digest(identity(resolved, request.context())), request.byteLength());
            try {
                final byte[] encrypted = transform(plaintext, resolved, request.context());
                return Mono.just(new DataKeyResult(
                        resolved, DestroyableSecret.copyOf(plaintext), encrypted));
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        });
    }

    @Override
    public Mono<SignatureResult> sign(final SignRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Signing request is required"));
            }
            final KeyReference resolved = resolve(request.key());
            return Mono.just(new SignatureResult(
                    resolved, request.algorithm(), signature(request.message(), resolved,
                    request.algorithm(), request.context())));
        });
    }

    @Override
    public Mono<VerificationResult> verify(final VerifyRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Verification request is required"));
            }
            final KeyReference resolved = resolve(request.key());
            final byte[] expected = signature(
                    request.message(), resolved, request.algorithm(), request.context());
            return Mono.just(new VerificationResult(
                    resolved, request.algorithm(), MessageDigest.isEqual(expected, request.signature())));
        });
    }

    @Override
    public Mono<RotationResult> rotate(final RotationRequest request) {
        return Mono.defer(() -> {
            if (request == null) {
                return Mono.error(KmsException.invalidRequest("Rotation request is required"));
            }
            final List<KeyVersion> entries = versions.computeIfAbsent(
                    request.alias(), ignored -> new ArrayList<>());
            synchronized (entries) {
                final Optional<KeyVersion> previous = entries.isEmpty()
                        ? Optional.empty() : Optional.of(entries.get(entries.size() - 1));
                final KeyVersion current = KeyVersion.of(
                        "opaque-" + versionSequence.incrementAndGet());
                entries.add(current);
                return Mono.just(new RotationResult(request.alias(), previous, current));
            }
        });
    }

    @Override
    public Flux<KeyVersion> versions(final KeyAlias alias) {
        return Flux.defer(() -> {
            if (alias == null) {
                return Flux.error(KmsException.invalidRequest("Key alias is required"));
            }
            final List<KeyVersion> entries = versions.get(alias);
            if (entries == null) {
                return Flux.empty();
            }
            synchronized (entries) {
                return Flux.fromIterable(List.copyOf(entries));
            }
        });
    }

    private KeyReference resolve(final KeyReference reference) {
        if (reference.version().isPresent()) {
            return reference;
        }
        final List<KeyVersion> entries = versions.get(reference.alias());
        if (entries == null || entries.isEmpty()) {
            throw new KmsException(KmsErrorCode.NOT_FOUND, "Key alias was not found", null);
        }
        synchronized (entries) {
            return KeyReference.version(reference.alias(), entries.get(entries.size() - 1));
        }
    }

    private static byte[] transform(final byte[] input, final KeyReference reference,
                                    final AuthenticatedContext context) {
        final byte[] mask = digest(identity(reference, context));
        final byte[] output = Arrays.copyOf(input, input.length);
        for (int index = 0; index < output.length; index++) {
            output[index] ^= mask[index % mask.length];
        }
        return output;
    }

    private static byte[] signature(final byte[] message, final KeyReference reference,
                                    final KmsAlgorithm algorithm,
                                    final AuthenticatedContext context) {
        final MessageDigest digest = sha256();
        digest.update(identity(reference, context));
        digest.update(algorithm.name().getBytes(StandardCharsets.UTF_8));
        return digest.digest(message);
    }

    private static byte[] identity(final KeyReference reference,
                                   final AuthenticatedContext context) {
        final String material = reference.alias().value() + ':'
                + reference.version().orElseThrow().value() + ':' + context.values();
        return material.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] digest(final byte[] input) {
        return sha256().digest(input);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JDK must provide SHA-256", exception);
        }
    }

    private static byte[] expand(final byte[] seed, final int size) {
        final byte[] result = new byte[size];
        int offset = 0;
        int counter = 0;
        while (offset < size) {
            final MessageDigest digest = sha256();
            digest.update(seed);
            final byte[] block = digest.digest(ByteBuffer.allocate(Integer.BYTES).putInt(counter++).array());
            final int length = Math.min(block.length, size - offset);
            System.arraycopy(block, 0, result, offset, length);
            offset += length;
        }
        return result;
    }
}
