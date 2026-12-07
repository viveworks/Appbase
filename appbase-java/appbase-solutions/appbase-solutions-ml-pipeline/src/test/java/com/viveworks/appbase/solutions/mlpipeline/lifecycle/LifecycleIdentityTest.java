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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LifecycleIdentityTest {

    @Test
    void test_AC3816_01_schema_fingerprint_is_canonical() {
        var first = CanonicalSchema.of(List.of(
                new SchemaField("age", SchemaFieldType.INT64, false),
                new SchemaField("segment", SchemaFieldType.STRING, true)));
        var equivalent = CanonicalSchema.of(List.of(
                new SchemaField("age", SchemaFieldType.INT64, false),
                new SchemaField("segment", SchemaFieldType.STRING, true)));
        var reordered = CanonicalSchema.of(List.of(
                new SchemaField("segment", SchemaFieldType.STRING, true),
                new SchemaField("age", SchemaFieldType.INT64, false)));

        assertEquals(first.fingerprint(), equivalent.fingerprint());
        assertNotEquals(first.fingerprint(), reordered.fingerprint());
        assertThrows(UnsupportedOperationException.class,
                () -> first.fields().add(new SchemaField("late", SchemaFieldType.BOOLEAN, false)));
    }

    @Test
    void test_AC3816_02_schema_ambiguity_fails_closed() {
        assertThrows(IllegalArgumentException.class, () -> CanonicalSchema.of(List.of(
                new SchemaField("feature", SchemaFieldType.FLOAT64, false),
                new SchemaField("feature", SchemaFieldType.FLOAT64, true))));
        assertThrows(IllegalArgumentException.class,
                () -> new SchemaField("bad:name", SchemaFieldType.STRING, false));
    }

    @Test
    void test_AC3816_03_activation_id_is_random_128_bit_identity() {
        var first = ActivationId.random();

        assertTrue(first.toString().matches("[0-9a-f]{32}"));
        assertEquals(first, ActivationId.fromHex(first.toString()));
        assertThrows(IllegalArgumentException.class,
                () -> ActivationId.fromHex("0123456789ABCDEF0123456789ABCDEF"));
    }

    @Test
    void test_AC3816_04_load_ticket_binds_exact_candidate_identity() {
        var input = CanonicalSchema.of(List.of(
                new SchemaField("feature", SchemaFieldType.FLOAT64, false)));
        var output = CanonicalSchema.of(List.of(
                new SchemaField("prediction", SchemaFieldType.FLOAT64, false)));
        var compatibility = new SparkCompatibility("3.5.1", "2.12", 21);
        var activationId = ActivationId.random();
        var digest = Sha256Digest.parse("a".repeat(64));

        var ticket = new ServingLoadTicket(
                "tenant-a", "churn", "v7", digest,
                input.fingerprint(), output.fingerprint(), activationId, compatibility);

        assertEquals(digest, ticket.artifactDigest());
        assertEquals(input.fingerprint(), ticket.inputSchemaFingerprint());
        assertEquals(output.fingerprint(), ticket.outputSchemaFingerprint());
        assertEquals(activationId, ticket.activationId());
        assertEquals(compatibility, ticket.compatibility());
    }

    @Test
    void test_AC3816_05_invalid_identity_components_fail_closed() {
        assertThrows(IllegalArgumentException.class, () -> Sha256Digest.parse("not-a-digest"));
        assertThrows(IllegalArgumentException.class, () -> new SparkCompatibility("", "2.12", 21));
        assertThrows(IllegalArgumentException.class, () -> new SparkCompatibility("3.5.1", "", 21));
        assertThrows(IllegalArgumentException.class, () -> new SparkCompatibility("3.5.1", "2.12", 0));
    }

    @Test
    void test_AC3816_09_activation_authority_rejects_substitution_and_cross_run_staleness() {
        var schema = CanonicalSchema.of(List.of(new SchemaField("value", SchemaFieldType.FLOAT64, false)));
        var fixedId = ActivationId.fromHex("0123456789abcdef0123456789abcdef");
        var authority = new ActivationAuthority(() -> fixedId);
        var ticket = authority.issue("tenant-a", "model", "v1", Sha256Digest.parse("c".repeat(64)),
                schema.fingerprint(), schema.fingerprint(), new SparkCompatibility("3.5.1", "2.12", 21));
        var substituted = new ServingLoadTicket("tenant-a", "model", "v1", Sha256Digest.parse("d".repeat(64)),
                schema.fingerprint(), schema.fingerprint(), fixedId, new SparkCompatibility("3.5.1", "2.12", 21));

        authority.requireCurrent(ticket);
        assertThrows(IllegalStateException.class, () -> authority.requireCurrent(substituted));
        assertThrows(IllegalStateException.class, () -> authority.issue("tenant-a", "model", "v2",
                Sha256Digest.parse("e".repeat(64)), schema.fingerprint(), schema.fingerprint(),
                new SparkCompatibility("3.5.1", "2.12", 21)));
        assertThrows(IllegalStateException.class, () -> new ActivationAuthority().requireCurrent(ticket));
    }
}
