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

import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of {@link ObjectStoreAccessor#listPage}'s results: the blobs in this page, plus the
 * cursor to fetch the next page -- empty when this was the last page.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ListPage {

    private final List<Blob> blobs;
    private final Optional<ListCursor> nextCursor;

    public ListPage(final List<Blob> blobs, final Optional<ListCursor> nextCursor) {
        this.blobs = List.copyOf(AppbaseUtil.notNull(blobs, "blobs"));
        this.nextCursor = AppbaseUtil.notNull(nextCursor, "nextCursor");
    }

    public List<Blob> getBlobs() {
        return blobs;
    }

    /**
     * Empty when this page's blobs are the last of the listing.
     *
     * @return the cursor to pass to {@link ObjectStoreAccessor#listPage} for the next page
     */
    public Optional<ListCursor> getNextCursor() {
        return nextCursor;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ListPage)) {
            return false;
        }
        final ListPage that = (ListPage) o;
        return blobs.equals(that.blobs) && nextCursor.equals(that.nextCursor);
    }

    @Override
    public int hashCode() {
        return Objects.hash(blobs, nextCursor);
    }

    @Override
    public String toString() {
        return "ListPage{blobs=" + blobs + ", nextCursor=" + nextCursor + '}';
    }
}
