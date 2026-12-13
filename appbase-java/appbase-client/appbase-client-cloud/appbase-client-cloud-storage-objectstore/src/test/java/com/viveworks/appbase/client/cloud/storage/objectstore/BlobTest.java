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

import java.time.Instant;
import java.util.Optional;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class BlobTest {

    private static Blob blob(final String key, final long size) {
        return new Blob(key, size, "etag-1", Optional.empty(), Instant.EPOCH);
    }

    @Test
    void rejectsBlankKeyAndEtag() {
        Assertions.assertThrows(RuntimeException.class, () -> new Blob("", 1, "e", Optional.empty(), Instant.EPOCH));
        Assertions.assertThrows(RuntimeException.class, () -> new Blob("k", 1, "", Optional.empty(), Instant.EPOCH));
    }

    @Test
    void rejectsNegativeSize() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new Blob("k", -1, "e", Optional.empty(), Instant.EPOCH));
    }

    @Test
    void rejectsNullVersionIdAndLastModified() {
        Assertions.assertThrows(RuntimeException.class, () -> new Blob("k", 1, "e", null, Instant.EPOCH));
        Assertions.assertThrows(RuntimeException.class, () -> new Blob("k", 1, "e", Optional.empty(), null));
    }

    @Test
    void equalsAndHashCode() {
        Assertions.assertEquals(blob("k", 1), blob("k", 1));
        Assertions.assertNotEquals(blob("k", 1), blob("k", 2));
        Assertions.assertNotEquals(blob("k1", 1), blob("k2", 1));
        Assertions.assertEquals(blob("k", 1).hashCode(), blob("k", 1).hashCode());
    }

    @Test
    void versionIdIsEmptyWhenNotSupplied() {
        Assertions.assertTrue(blob("k", 1).getVersionId().isEmpty());
    }
}
