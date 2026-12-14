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
 * Opaque provider-issued handle for one in-progress multipart upload.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MultipartUpload {

    /** Maximum provider upload-identifier length retained by the neutral contract. */
    public static final int MAX_UPLOAD_ID_LENGTH = 2048;

    private final String uploadId;
    private final String key;

    private MultipartUpload(final String uploadId, final String key) {
        this.uploadId = uploadId;
        this.key = key;
    }

    /**
     * Wraps a provider-issued upload identifier and its object key.
     *
     * @param uploadId opaque provider upload identifier
     * @param key destination object key
     * @return a multipart upload handle
     * @throws IllegalArgumentException when either argument is invalid
     */
    public static MultipartUpload of(final String uploadId, final String key) {
        if (uploadId == null || uploadId.isBlank() || uploadId.length() > MAX_UPLOAD_ID_LENGTH ||
                containsUnsafeCharacter(uploadId))
        {
            throw new IllegalArgumentException("uploadId must be non-blank, bounded, and contain no controls");
        }
        ObjectKeys.requireValid(key);
        return new MultipartUpload(uploadId, key);
    }

    /**
     * Returns the provider-issued upload identifier.
     *
     * @return the opaque provider upload identifier
     */
    public String getUploadId() {
        return uploadId;
    }

    /**
     * Returns the upload's destination object key.
     *
     * @return the upload's destination object key
     */
    public String getKey() {
        return key;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MultipartUpload)) {
            return false;
        }
        final MultipartUpload that = (MultipartUpload) o;
        return uploadId.equals(that.uploadId) && key.equals(that.key);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uploadId, key);
    }

    @Override
    public String toString() {
        return "MultipartUpload{uploadId='[REDACTED]', key='[REDACTED]'}";
    }

    private static boolean containsUnsafeCharacter(final String value) {
        return value.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT);
    }
}
