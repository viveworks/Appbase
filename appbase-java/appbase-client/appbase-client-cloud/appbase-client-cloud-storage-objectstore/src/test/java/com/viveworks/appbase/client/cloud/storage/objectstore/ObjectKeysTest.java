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
class ObjectKeysTest {

    @Test
    void acceptsARealisticPathLikeKey() {
        Assertions.assertEquals("a/b/c.txt", ObjectKeys.requireValid("a/b/c.txt"));
    }

    @Test
    void acceptsExactlyTheLengthBound() {
        final String atBound = "k".repeat(1024);
        Assertions.assertEquals(atBound, ObjectKeys.requireValid(atBound));
    }

    @Test
    void rejectsOverTheLengthBound() {
        final String overBound = "k".repeat(1025);
        Assertions.assertThrows(IllegalArgumentException.class, () -> ObjectKeys.requireValid(overBound));
    }

    @Test
    void rejectsAControlCharacterAnywhereInTheKey() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> ObjectKeys.requireValid("a\nb"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> ObjectKeys.requireValid("a" + (char) 0 + "b"));
    }

    @Test
    void rejectsBlank() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> ObjectKeys.requireValid(""));
        Assertions.assertThrows(IllegalArgumentException.class, () -> ObjectKeys.requireValid("   "));
    }
}
