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

package com.viveworks.appbase.client.cloud.storage.objectstore;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class PutConditionTest {

    @Test
    void alwaysHasNoExpectedEtagAndIsNotIfAbsent() {
        final PutCondition always = PutCondition.always();
        Assertions.assertFalse(always.isIfAbsent());
        Assertions.assertTrue(always.getExpectedEtag().isEmpty());
    }

    @Test
    void ifAbsentIsNotIfMatchAndHasNoExpectedEtag() {
        final PutCondition ifAbsent = PutCondition.ifAbsent();
        Assertions.assertTrue(ifAbsent.isIfAbsent());
        Assertions.assertTrue(ifAbsent.getExpectedEtag().isEmpty());
    }

    @Test
    void ifMatchCarriesTheExpectedEtagAndIsNotIfAbsent() {
        final PutCondition ifMatch = PutCondition.ifMatch("abc123");
        Assertions.assertFalse(ifMatch.isIfAbsent());
        Assertions.assertEquals("abc123", ifMatch.getExpectedEtag().orElseThrow());
    }

    @Test
    void ifMatchRejectsABlankEtag() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> PutCondition.ifMatch(""));
        Assertions.assertThrows(IllegalArgumentException.class, () -> PutCondition.ifMatch(null));
    }

    @Test
    void ifMatchRejectsOverBoundControlAndBidiEtags() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> PutCondition.ifMatch("x".repeat(PutCondition.MAX_ETAG_LENGTH + 1)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> PutCondition.ifMatch("etag\nvalue"));
        final String bidiEtag = "etag" + Character.toString(0x202E) + "value";
        Assertions.assertThrows(IllegalArgumentException.class, () -> PutCondition.ifMatch(bidiEtag));
    }

    @Test
    void diagnosticStringNeverDisclosesTheExpectedEtag() {
        final String rawEtag = "secret-provider-etag";
        final String diagnostic = PutCondition.ifMatch(rawEtag).toString();

        Assertions.assertFalse(diagnostic.contains(rawEtag));
        Assertions.assertTrue(diagnostic.contains("<redacted>"));
    }

    @Test
    void equalsAndHashCodeAreConsistentAcrossTheThreeKinds() {
        Assertions.assertEquals(PutCondition.always(), PutCondition.always());
        Assertions.assertEquals(PutCondition.ifAbsent(), PutCondition.ifAbsent());
        Assertions.assertEquals(PutCondition.ifMatch("x"), PutCondition.ifMatch("x"));
        Assertions.assertNotEquals(PutCondition.always(), PutCondition.ifAbsent());
        Assertions.assertNotEquals(PutCondition.ifMatch("x"), PutCondition.ifMatch("y"));
        Assertions.assertEquals(PutCondition.ifMatch("x").hashCode(), PutCondition.ifMatch("x").hashCode());
    }
}
