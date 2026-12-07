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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;

public record CanonicalSchema(List<SchemaField> fields, Sha256Digest fingerprint) {
    private static final String CANONICAL_FORMAT = "appbase-canonical-schema/v1";

    public CanonicalSchema {
        fields = List.copyOf(fields);
        if (fields.isEmpty()) {
            throw new IllegalArgumentException("schema must contain at least one field");
        }
        if (new HashSet<>(fields.stream().map(SchemaField::name).toList()).size() != fields.size()) {
            throw new IllegalArgumentException("schema field names must be unique");
        }
        if (!digest(canonicalBytes(fields)).equals(fingerprint)) {
            throw new IllegalArgumentException("schema fingerprint does not match canonical fields");
        }
    }

    public static CanonicalSchema of(List<SchemaField> fields) {
        var copy = List.copyOf(fields);
        return new CanonicalSchema(copy, digest(canonicalBytes(copy)));
    }

    private static byte[] canonicalBytes(List<SchemaField> fields) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            writeUtf8(out, CANONICAL_FORMAT);
            out.writeInt(fields.size());
            for (var field : fields) {
                writeUtf8(out, field.name());
                writeUtf8(out, field.type().name());
                out.writeBoolean(field.nullable());
            }
            out.flush();
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException("in-memory schema encoding failed", impossible);
        }
    }

    private static void writeUtf8(DataOutputStream out, String value) throws IOException {
        var encoded = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(encoded.length);
        out.write(encoded);
    }

    private static Sha256Digest digest(byte[] bytes) {
        try {
            return new Sha256Digest(java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
