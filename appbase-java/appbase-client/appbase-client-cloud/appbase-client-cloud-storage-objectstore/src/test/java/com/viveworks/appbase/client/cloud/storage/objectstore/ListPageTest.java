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

import com.viveworks.appbase.core.AppbaseRuntimeException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class ListPageTest {

    @Test
    void rejectsNullBlobsAndNullNextCursor() {
        Assertions.assertThrows(AppbaseRuntimeException.class, () -> new ListPage(null, Optional.empty()));
        Assertions.assertThrows(AppbaseRuntimeException.class, () -> new ListPage(List.of(), null));
    }

    @Test
    void carriesItsBlobsAndNextCursor() {
        final Blob blob = new Blob("k", 1L, "etag", Optional.empty(), Instant.EPOCH);
        final ListPage page = new ListPage(List.of(blob), Optional.of(ListCursor.of("k")));
        Assertions.assertEquals(List.of(blob), page.getBlobs());
        Assertions.assertEquals(ListCursor.of("k"), page.getNextCursor().orElseThrow());
    }

    @Test
    void emptyNextCursorMeansLastPage() {
        final ListPage page = new ListPage(List.of(), Optional.empty());
        Assertions.assertTrue(page.getNextCursor().isEmpty());
    }

    @Test
    void equalsAndHashCodeAreConsistent() {
        final Blob blob = new Blob("k", 1L, "etag", Optional.empty(), Instant.EPOCH);
        Assertions.assertEquals(
                new ListPage(List.of(blob), Optional.empty()), new ListPage(List.of(blob), Optional.empty()));
        Assertions.assertEquals(
                new ListPage(List.of(blob), Optional.empty()).hashCode(),
                new ListPage(List.of(blob), Optional.empty()).hashCode());
        Assertions.assertNotEquals(
                new ListPage(List.of(blob), Optional.empty()),
                new ListPage(List.of(), Optional.empty()));
    }
}
