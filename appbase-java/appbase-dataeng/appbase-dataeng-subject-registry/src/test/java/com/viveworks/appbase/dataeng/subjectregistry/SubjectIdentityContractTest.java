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

package com.viveworks.appbase.dataeng.subjectregistry;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SubjectIdentityContractTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void canonicalIdentityRoundTripsWithoutLosingTenantAuthority() throws Exception {
        final CanonicalSubjectRef expected = new CanonicalSubjectRef("tenant-a", "subject-17");

        final String json = objectMapper.writeValueAsString(expected);

        assertEquals(expected, objectMapper.readValue(json, CanonicalSubjectRef.class));
    }

    @Test
    void generationMustBePositiveAndSubjectBound() {
        final CanonicalSubjectRef subject = new CanonicalSubjectRef("tenant-a", "subject-17");

        assertThrows(IllegalArgumentException.class, () -> new ErasureGeneration(subject, 0));
        assertThrows(NullPointerException.class, () -> new ErasureGeneration(null, 1));
    }

    @Test
    void rawIdentifierNeverPrintsSensitiveValue() {
        final RawSubjectIdentifier identifier =
                new RawSubjectIdentifier("email", "customer-directory", "person@example.test");

        assertFalse(identifier.toString().contains("person@example.test"));
    }

    @Test
    void identityRejectsBlankAuthority() {
        assertThrows(IllegalArgumentException.class, () -> new CanonicalSubjectRef(" ", "subject"));
        assertThrows(IllegalArgumentException.class, () -> new CanonicalSubjectRef("tenant", " "));
    }
}
