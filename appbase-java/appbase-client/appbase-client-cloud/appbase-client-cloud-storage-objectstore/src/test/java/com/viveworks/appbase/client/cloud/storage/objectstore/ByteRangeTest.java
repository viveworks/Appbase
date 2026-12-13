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
class ByteRangeTest {

    @Test
    void rejectsANegativeStart() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> ByteRange.from(-1));
    }

    @Test
    void rejectsAnEndBeforeStart() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> ByteRange.of(5, 4));
    }

    @Test
    void ofAcceptsAnEndEqualToStart() {
        final ByteRange range = ByteRange.of(5, 5);
        Assertions.assertEquals(5L, range.getStart());
        Assertions.assertEquals(5L, range.getEnd().getAsLong());
    }

    @Test
    void fromHasNoEnd() {
        final ByteRange range = ByteRange.from(3);
        Assertions.assertTrue(range.getEnd().isEmpty());
    }

    @Test
    void equalsAndHashCode() {
        Assertions.assertEquals(ByteRange.of(1, 2), ByteRange.of(1, 2));
        Assertions.assertNotEquals(ByteRange.of(1, 2), ByteRange.of(1, 3));
        Assertions.assertNotEquals(ByteRange.from(1), ByteRange.of(1, 2));
        Assertions.assertEquals(ByteRange.of(1, 2).hashCode(), ByteRange.of(1, 2).hashCode());
    }
}
