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

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KmsCoreAcceptanceTest {

    @Test
    void test_AC3363_1_reactiveProviderHonorsDemandCancellationAndFailClosedValidation() {
        final KeyAlias alias = KeyAlias.of("tenant-data");
        final DeterministicKmsProvider provider = new DeterministicKmsProvider(
                Map.of(alias, List.of(KeyVersion.of("opaque-a"), KeyVersion.of("opaque-b"))));

        StepVerifier.create(provider.versions(alias), 0)
                .thenRequest(1)
                .expectNext(KeyVersion.of("opaque-a"))
                .thenCancel()
                .verify();

        StepVerifier.create(provider.encrypt(null))
                .expectErrorSatisfies(error -> {
                    assertTrue(error instanceof KmsException);
                    assertEquals(KmsErrorCode.INVALID_REQUEST, ((KmsException) error).code());
                })
                .verify();
    }

    @Test
    void test_AC3363_2_aliasAndVersionRemainPortableOpaqueIdentities() {
        final KeyAlias alias = KeyAlias.of("billing-signing");
        final KeyVersion version = KeyVersion.of("opaque-version-7");
        final KeyReference reference = KeyReference.version(alias, version);

        assertEquals(alias, reference.alias());
        assertEquals(version, reference.version().orElseThrow());
        assertFalse(reference.toString().contains("arn:"));
        assertFalse(reference.toString().contains("projects/"));
        assertThrows(IllegalArgumentException.class, () -> KeyAlias.of("arn:aws:kms:region:key/id"));
    }

    @Test
    void test_AC3363_3_plaintextKeyIsBoundedDestroyableAndNeverSerializableOrPrintable() {
        final byte[] source = "top-secret-data-key".getBytes(StandardCharsets.UTF_8);
        final DestroyableSecret secret = DestroyableSecret.copyOf(source);
        source[0] = 0;

        assertArrayEquals("top-secret-data-key".getBytes(StandardCharsets.UTF_8), secret.copyBytes());
        assertFalse(Serializable.class.isAssignableFrom(secret.getClass()));
        assertNotEquals("top-secret-data-key", secret.toString());
        assertEquals("DestroyableSecret[REDACTED]", secret.toString());

        secret.close();
        assertTrue(secret.isDestroyed());
        assertThrows(IllegalStateException.class, secret::copyBytes);
    }

    @Test
    void test_AC3363_4_modelsDefensivelyCopyAndErrorsRedactSensitiveProviderDetails() {
        final byte[] plaintext = "payload".getBytes(StandardCharsets.UTF_8);
        final EncryptRequest request = new EncryptRequest(
                KeyReference.alias(KeyAlias.of("portable-key")),
                KmsAlgorithm.AES_256_GCM,
                plaintext,
                AuthenticatedContext.of(Map.of("tenant", "t-1")));
        plaintext[0] = 0;

        assertArrayEquals("payload".getBytes(StandardCharsets.UTF_8), request.plaintext());
        final byte[] exposed = request.plaintext();
        exposed[0] = 0;
        assertArrayEquals("payload".getBytes(StandardCharsets.UTF_8), request.plaintext());

        final KmsException error = KmsException.providerFailure(
                "request failed", "provider said token=secret-value", "correlation-17");
        assertEquals(KmsErrorCode.PROVIDER_FAILURE, error.code());
        assertEquals("correlation-17", error.correlationId().orElseThrow());
        assertFalse(error.getMessage().contains("secret-value"));
        assertFalse(error.toString().contains("provider said"));
    }
}
