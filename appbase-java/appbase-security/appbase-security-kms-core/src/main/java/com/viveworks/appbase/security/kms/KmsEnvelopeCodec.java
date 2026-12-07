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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Bounded versioned binary codec for transporting authenticated KMS envelopes. */
public final class KmsEnvelopeCodec {
    private static final int MAGIC = 0x41424B4D;
    private static final int FORMAT_VERSION = 1;
    private static final int MAX_ENCODED_BYTES = 16 * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 512;

    private KmsEnvelopeCodec() {
    }

    /** Encodes one envelope without serializing plaintext or authenticated context. */
    public static byte[] encode(final EncryptedEnvelope envelope) {
        Objects.requireNonNull(envelope, "envelope");
        try {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            final DataOutputStream output = new DataOutputStream(bytes);
            output.writeInt(MAGIC);
            output.writeByte(FORMAT_VERSION);
            writeString(output, envelope.key().alias().value());
            writeString(output, envelope.key().version().orElseThrow().value());
            writeString(output, envelope.keyEncryptionAlgorithm().name());
            writeString(output, envelope.contentAlgorithm().name());
            writeBytes(output, envelope.encryptedDataKey());
            writeBytes(output, envelope.nonce());
            writeBytes(output, envelope.ciphertext());
            output.flush();
            final byte[] encoded = bytes.toByteArray();
            if (encoded.length > MAX_ENCODED_BYTES) {
                throw KmsException.invalidRequest("Encoded KMS envelope exceeds the transport bound");
            }
            return encoded;
        } catch (IOException exception) {
            throw new IllegalStateException("In-memory KMS envelope encoding failed", exception);
        }
    }

    /** Decodes one envelope and rejects truncation, trailing bytes, and oversized fields. */
    public static EncryptedEnvelope decode(final byte[] encoded) {
        Objects.requireNonNull(encoded, "encoded");
        if (encoded.length == 0 || encoded.length > MAX_ENCODED_BYTES) {
            throw malformed();
        }
        try {
            final DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded));
            if (input.readInt() != MAGIC || input.readUnsignedByte() != FORMAT_VERSION) {
                throw malformed();
            }
            final KeyAlias alias = KeyAlias.of(readString(input));
            final KeyVersion version = KeyVersion.of(readString(input));
            final KmsAlgorithm keyAlgorithm = KmsAlgorithm.valueOf(readString(input));
            final KmsAlgorithm contentAlgorithm = KmsAlgorithm.valueOf(readString(input));
            final byte[] encryptedDataKey = readBytes(input, MAX_ENCODED_BYTES);
            final byte[] nonce = readBytes(input, EncryptedEnvelope.GCM_NONCE_BYTES);
            final byte[] ciphertext = readBytes(input, MAX_ENCODED_BYTES);
            if (input.available() != 0) {
                throw malformed();
            }
            return new EncryptedEnvelope(KeyReference.version(alias, version), keyAlgorithm,
                    contentAlgorithm, encryptedDataKey, nonce, ciphertext);
        } catch (IOException | IllegalArgumentException exception) {
            throw malformed();
        }
    }

    private static String readString(final DataInputStream input) throws IOException {
        return new String(readBytes(input, MAX_TEXT_BYTES), StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(final DataInputStream input, final int maximum)
            throws IOException {
        final int length = input.readInt();
        if (length < 1 || length > maximum || length > input.available()) {
            throw malformed();
        }
        return input.readNBytes(length);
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

    private static KmsException malformed() {
        return KmsException.invalidRequest("Malformed KMS envelope");
    }
}
