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

import java.util.Arrays;
import java.util.Objects;

/** Version-pinned authenticated envelope containing only encrypted key and payload material. */
public record EncryptedEnvelope(KeyReference key, KmsAlgorithm keyEncryptionAlgorithm,
                                KmsAlgorithm contentAlgorithm, byte[] encryptedDataKey,
                                byte[] nonce, byte[] ciphertext) {
    public static final int GCM_NONCE_BYTES = 12;

    public EncryptedEnvelope {
        Objects.requireNonNull(key, "key");
        if (key.version().isEmpty()) {
            throw new IllegalArgumentException("Encrypted envelopes must pin a key version");
        }
        Objects.requireNonNull(keyEncryptionAlgorithm, "keyEncryptionAlgorithm");
        Objects.requireNonNull(contentAlgorithm, "contentAlgorithm");
        if (contentAlgorithm != KmsAlgorithm.AES_256_GCM) {
            throw new IllegalArgumentException("Unsupported envelope content algorithm");
        }
        encryptedDataKey = ByteValue.copyRequired(encryptedDataKey, "encryptedDataKey");
        nonce = ByteValue.copyRequired(nonce, "nonce");
        if (nonce.length != GCM_NONCE_BYTES) {
            throw new IllegalArgumentException("AES-GCM nonce must be 12 bytes");
        }
        ciphertext = ByteValue.copyRequired(ciphertext, "ciphertext");
    }

    @Override
    public byte[] encryptedDataKey() {
        return Arrays.copyOf(encryptedDataKey, encryptedDataKey.length);
    }

    @Override
    public byte[] nonce() {
        return Arrays.copyOf(nonce, nonce.length);
    }

    @Override
    public byte[] ciphertext() {
        return Arrays.copyOf(ciphertext, ciphertext.length);
    }

    @Override
    public String toString() {
        return "EncryptedEnvelope[key=" + key + ", keyEncryptionAlgorithm="
                + keyEncryptionAlgorithm + ", contentAlgorithm=" + contentAlgorithm
                + ", encryptedDataKey=REDACTED, nonce=REDACTED, ciphertext=REDACTED]";
    }
}
