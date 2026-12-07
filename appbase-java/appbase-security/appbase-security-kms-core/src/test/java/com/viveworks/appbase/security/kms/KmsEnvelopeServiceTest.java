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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KmsEnvelopeServiceTest {
    private static final KeyAlias ALIAS = KeyAlias.of("envelope-key");
    private static final KeyVersion VERSION = KeyVersion.of("opaque-v1");
    private static final AuthenticatedContext CONTEXT = AuthenticatedContext.of(
            Map.of("tenant", "tenant-7", "purpose", "orders"));

    @Test
    void test_AC3368_1_roundTripsWithRandomizedCiphertextAndEagerKeyDestruction() {
        final DeterministicKmsProvider provider = provider();
        final KmsEnvelopeService service = new KmsEnvelopeService(provider);
        final EnvelopeEncryptRequest request = request("sensitive-order");

        StepVerifier.create(Mono.zip(service.encrypt(request), service.encrypt(request)))
                .assertNext(pair -> {
                    assertFalse(Arrays.equals(pair.getT1().nonce(), pair.getT2().nonce()));
                    assertFalse(Arrays.equals(pair.getT1().ciphertext(), pair.getT2().ciphertext()));
                })
                .verifyComplete();
        assertTrue(provider.lastIssuedSecret().orElseThrow().isDestroyed());

        StepVerifier.create(service.encrypt(request)
                        .flatMap(envelope -> service.decrypt(
                                new EnvelopeDecryptRequest(envelope, CONTEXT))))
                .assertNext(result -> assertArrayEquals(
                        "sensitive-order".getBytes(StandardCharsets.UTF_8), result.plaintext()))
                .verifyComplete();
        assertTrue(provider.lastIssuedSecret().orElseThrow().isDestroyed());
    }

    @Test
    void test_AC3368_1_tamperContextKeyVersionAndAlgorithmFailClosed() {
        final DeterministicKmsProvider provider = provider();
        final KmsEnvelopeService service = new KmsEnvelopeService(provider);
        final AtomicReference<EncryptedEnvelope> captured = new AtomicReference<>();
        StepVerifier.create(service.encrypt(request("payload")))
                .assertNext(captured::set)
                .verifyComplete();
        final EncryptedEnvelope envelope = captured.get();

        final byte[] tamperedCiphertext = envelope.ciphertext();
        tamperedCiphertext[0] ^= 1;
        expectIntegrity(service, copy(envelope, envelope.key(), envelope.keyEncryptionAlgorithm(),
                tamperedCiphertext), CONTEXT);
        expectIntegrity(service, envelope, AuthenticatedContext.of(Map.of("tenant", "other")));
        expectIntegrity(service, copy(envelope,
                KeyReference.version(KeyAlias.of("wrong-key"), VERSION),
                envelope.keyEncryptionAlgorithm(), envelope.ciphertext()), CONTEXT);
        expectIntegrity(service, copy(envelope,
                KeyReference.version(ALIAS, KeyVersion.of("opaque-rollback")),
                envelope.keyEncryptionAlgorithm(), envelope.ciphertext()), CONTEXT);
        expectIntegrity(service, copy(envelope, envelope.key(), KmsAlgorithm.RSA_OAEP_SHA256,
                envelope.ciphertext()), CONTEXT);
    }

    @Test
    void test_AC3368_2_capabilityAndPayloadChecksPrecedeProviderInvocation() {
        final KmsCapabilities bounded = new KmsCapabilities(
                Set.of(KmsAlgorithm.AES_256_GCM), 4, 4, true);
        final DeterministicKmsProvider provider = new DeterministicKmsProvider(
                Map.of(ALIAS, List.of(VERSION)), bounded);
        final KmsEnvelopeService service = new KmsEnvelopeService(provider);

        StepVerifier.create(service.encrypt(request("oversized")))
                .expectErrorSatisfies(error -> assertTrue(error instanceof KmsException))
                .verify();
        StepVerifier.create(service.encrypt(new EnvelopeEncryptRequest(
                        KeyReference.alias(ALIAS), KmsAlgorithm.RSA_OAEP_SHA256,
                        new byte[]{1}, CONTEXT)))
                .expectErrorSatisfies(error -> assertTrue(error instanceof KmsException))
                .verify();
        assertTrue(provider.transportInvocations() == 0);
    }

    @Test
    void test_AC3368_3_rotationRetainsOldVersionAndRejectsVersionRollback() {
        final DeterministicKmsProvider provider = provider();
        final KmsEnvelopeService service = new KmsEnvelopeService(provider);
        final EnvelopeEncryptRequest request = request("rotating-payload");

        StepVerifier.create(service.encrypt(request).flatMap(oldEnvelope ->
                        provider.rotate(new RotationRequest(ALIAS,
                                        Set.of(KeyPurpose.ENCRYPT_DECRYPT), KmsAlgorithm.AES_256_GCM))
                                .then(service.encrypt(request))
                                .flatMap(newEnvelope -> Mono.zip(
                                        service.decrypt(new EnvelopeDecryptRequest(oldEnvelope, CONTEXT)),
                                        service.decrypt(new EnvelopeDecryptRequest(newEnvelope, CONTEXT)))
                                        .doOnNext(results -> {
                                            assertNotEquals(oldEnvelope.key(), newEnvelope.key());
                                            assertArrayEquals(results.getT1().plaintext(),
                                                    results.getT2().plaintext());
                                            final EncryptedEnvelope rolledBack = copy(newEnvelope,
                                                    oldEnvelope.key(),
                                                    newEnvelope.keyEncryptionAlgorithm(),
                                                    newEnvelope.ciphertext());
                                            expectIntegrity(service, rolledBack, CONTEXT);
                                        }))))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void test_AC3368_1_codecRejectsMalformedTruncatedAndTrailingEnvelopes() {
        final DeterministicKmsProvider provider = provider();
        final KmsEnvelopeService service = new KmsEnvelopeService(provider);
        final AtomicReference<EncryptedEnvelope> captured = new AtomicReference<>();
        StepVerifier.create(service.encrypt(request("codec"))).assertNext(captured::set).verifyComplete();

        final byte[] encoded = KmsEnvelopeCodec.encode(captured.get());
        final EncryptedEnvelope decoded = KmsEnvelopeCodec.decode(encoded);
        assertArrayEquals(captured.get().ciphertext(), decoded.ciphertext());
        assertThrows(KmsException.class,
                () -> KmsEnvelopeCodec.decode(Arrays.copyOf(encoded, encoded.length - 1)));
        final byte[] trailing = Arrays.copyOf(encoded, encoded.length + 1);
        assertThrows(KmsException.class, () -> KmsEnvelopeCodec.decode(trailing));
        final byte[] corruptHeader = Arrays.copyOf(encoded, encoded.length);
        corruptHeader[0] ^= 1;
        assertThrows(KmsException.class, () -> KmsEnvelopeCodec.decode(corruptHeader));
    }

    private static DeterministicKmsProvider provider() {
        return new DeterministicKmsProvider(Map.of(ALIAS, List.of(VERSION)));
    }

    private static EnvelopeEncryptRequest request(final String plaintext) {
        return new EnvelopeEncryptRequest(KeyReference.alias(ALIAS), KmsAlgorithm.AES_256_GCM,
                plaintext.getBytes(StandardCharsets.UTF_8), CONTEXT);
    }

    private static EncryptedEnvelope copy(final EncryptedEnvelope envelope,
                                          final KeyReference key,
                                          final KmsAlgorithm keyAlgorithm,
                                          final byte[] ciphertext) {
        return new EncryptedEnvelope(key, keyAlgorithm, envelope.contentAlgorithm(),
                envelope.encryptedDataKey(), envelope.nonce(), ciphertext);
    }

    private static void expectIntegrity(final KmsEnvelopeService service,
                                        final EncryptedEnvelope envelope,
                                        final AuthenticatedContext context) {
        StepVerifier.create(service.decrypt(new EnvelopeDecryptRequest(envelope, context)))
                .expectErrorSatisfies(error -> {
                    assertTrue(error instanceof KmsException);
                    assertTrue(((KmsException) error).code() == KmsErrorCode.INTEGRITY_FAILURE);
                })
                .verify();
    }
}
