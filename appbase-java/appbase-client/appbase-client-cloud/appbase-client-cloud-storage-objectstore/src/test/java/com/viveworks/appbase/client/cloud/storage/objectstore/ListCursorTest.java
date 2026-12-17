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
class ListCursorTest {

    @Test
    void carriesTheGivenToken() {
        Assertions.assertEquals("abc", ListCursor.of("abc").getToken());
    }

    @Test
    void rejectsABlankToken() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> ListCursor.of(""));
        Assertions.assertThrows(IllegalArgumentException.class, () -> ListCursor.of(" "));
        Assertions.assertThrows(IllegalArgumentException.class, () -> ListCursor.of(null));
    }

    @Test
    void rejectsOverBoundControlAndBidiTokens() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> ListCursor.of("x".repeat(ListCursor.MAX_TOKEN_LENGTH + 1)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> ListCursor.of("token\nvalue"));
        final String bidiToken = "token" + Character.toString(0x202E) + "value";
        Assertions.assertThrows(IllegalArgumentException.class, () -> ListCursor.of(bidiToken));
    }

    @Test
    void diagnosticStringNeverDisclosesTheOpaqueToken() {
        final String rawToken = "secret-provider-token";
        final String diagnostic = ListCursor.of(rawToken).toString();

        Assertions.assertFalse(diagnostic.contains(rawToken));
        Assertions.assertTrue(diagnostic.contains("<redacted>"));
    }

    @Test
    void equalsAndHashCodeAreConsistent() {
        Assertions.assertEquals(ListCursor.of("x"), ListCursor.of("x"));
        Assertions.assertEquals(ListCursor.of("x").hashCode(), ListCursor.of("x").hashCode());
        Assertions.assertNotEquals(ListCursor.of("x"), ListCursor.of("y"));
    }
}
