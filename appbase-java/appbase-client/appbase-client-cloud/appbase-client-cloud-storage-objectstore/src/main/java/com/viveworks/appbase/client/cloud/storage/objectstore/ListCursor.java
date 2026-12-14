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

import java.util.Objects;

/**
 * An opaque token naming where {@link ObjectStoreAccessor#listPage} should resume, matching the
 * continuation-token shape every provider this SPI targets already uses (S3
 * {@code ContinuationToken}/{@code NextContinuationToken}, GCS {@code pageToken}, Azure Blob
 * {@code continuationToken}): a caller stores the token from one page's {@code nextCursor} and
 * passes it back to fetch the next one, with no obligation to decode or inspect it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ListCursor {

    private final String token;

    private ListCursor(final String token) {
        this.token = token;
    }

    /**
     * Wraps a provider-issued (or, for the in-memory fake, locally assigned) continuation token.
     *
     * @param token the opaque continuation token; never blank
     * @return a new {@link ListCursor}
     * @throws IllegalArgumentException if {@code token} is {@code null} or blank
     */
    public static ListCursor of(final String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("token must not be blank");
        }
        return new ListCursor(token);
    }

    public String getToken() {
        return token;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ListCursor)) {
            return false;
        }
        final ListCursor that = (ListCursor) o;
        return token.equals(that.token);
    }

    @Override
    public int hashCode() {
        return Objects.hash(token);
    }

    @Override
    public String toString() {
        return "ListCursor{token='" + token + "'}";
    }
}
