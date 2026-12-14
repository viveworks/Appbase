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
 * Provider receipt for one successfully uploaded multipart part.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MultipartPart {

    /** Maximum provider part-etag length retained by the neutral contract. */
    public static final int MAX_ETAG_LENGTH = 2048;

    private final String etag;
    private final int partNumber;

    /**
     * Creates a provider part receipt.
     *
     * @param partNumber part number, 1 to {@link ObjectStoreAccessor#MAX_MULTIPART_PARTS}
     * @param etag opaque provider etag
     * @throws IllegalArgumentException when either argument is outside its supported bounds
     */
    public MultipartPart(final int partNumber, final String etag) {
        if (partNumber < 1 || partNumber > ObjectStoreAccessor.MAX_MULTIPART_PARTS) {
            throw new IllegalArgumentException("partNumber is outside the supported range");
        }
        if (etag == null || etag.isBlank() || etag.length() > MAX_ETAG_LENGTH ||
                containsUnsafeCharacter(etag))
        {
            throw new IllegalArgumentException("etag must be non-blank, bounded, and contain no controls");
        }
        this.partNumber = partNumber;
        this.etag = etag;
    }

    /**
     * Returns this receipt's part number.
     *
     * @return the part number
     */
    public int getPartNumber() {
        return partNumber;
    }

    /**
     * Returns the provider etag needed to complete the upload.
     *
     * @return the opaque provider etag required for completion
     */
    public String getEtag() {
        return etag;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MultipartPart)) {
            return false;
        }
        final MultipartPart that = (MultipartPart) o;
        return partNumber == that.partNumber && etag.equals(that.etag);
    }

    @Override
    public int hashCode() {
        return Objects.hash(partNumber, etag);
    }

    @Override
    public String toString() {
        return "MultipartPart{partNumber=" + partNumber + ", etag='[REDACTED]'}";
    }

    private static boolean containsUnsafeCharacter(final String value) {
        return value.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT);
    }
}
