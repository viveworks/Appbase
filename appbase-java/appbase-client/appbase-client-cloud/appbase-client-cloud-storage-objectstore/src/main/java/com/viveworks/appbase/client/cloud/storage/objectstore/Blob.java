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

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One object's metadata, as returned by {@link ObjectStoreAccessor#list}. Carries no content --
 * list results are metadata-only on every provider this SPI targets (S3 {@code ListObjectsV2},
 * GCS {@code list}, Azure Blob {@code listBlobs} all return metadata, never bytes, in their list
 * response).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class Blob {

    private final String key;
    private final long sizeBytes;
    private final String etag;
    private final Optional<String> versionId;
    private final Instant lastModified;

    public Blob(final String key, final long sizeBytes, final String etag,
                final Optional<String> versionId, final Instant lastModified)
    {
        this.key = AppbaseUtil.notBlank(key, "key").toString();
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative: " + sizeBytes);
        }
        this.sizeBytes = sizeBytes;
        this.etag = AppbaseUtil.notBlank(etag, "etag").toString();
        this.versionId = AppbaseUtil.notNull(versionId, "versionId");
        this.lastModified = AppbaseUtil.notNull(lastModified, "lastModified");
    }

    public String getKey() {
        return key;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getEtag() {
        return etag;
    }

    /**
     * Empty when the backing store/leaf has no object-versioning concept enabled for this key.
     *
     * @return the provider's version id for this object, if versioning is enabled
     */
    public Optional<String> getVersionId() {
        return versionId;
    }

    public Instant getLastModified() {
        return lastModified;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Blob)) {
            return false;
        }
        final Blob that = (Blob) o;
        return sizeBytes == that.sizeBytes &&
                key.equals(that.key) &&
                etag.equals(that.etag) &&
                versionId.equals(that.versionId) &&
                lastModified.equals(that.lastModified);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, sizeBytes, etag, versionId, lastModified);
    }

    @Override
    public String toString() {
        return "Blob{" +
                "key='" + key + '\'' +
                ", sizeBytes=" + sizeBytes +
                ", etag='" + etag + '\'' +
                ", versionId=" + versionId +
                ", lastModified=" + lastModified +
                '}';
    }
}
