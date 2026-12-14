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
 * Provider-neutral receipt for one successfully uploaded multipart part. The opaque completion
 * token is an S3 part etag, an Azure block id, or a GCS resumable-upload committed-offset token;
 * callers preserve it without interpreting provider-specific contents.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class MultipartPart {

    /** Maximum opaque provider completion-token length retained by the neutral contract. */
    public static final int MAX_COMPLETION_TOKEN_LENGTH = 2048;

    private final String completionToken;
    private final int partNumber;

    /**
     * Creates a provider part receipt.
     *
     * @param partNumber part number, 1 to {@link ObjectStoreAccessor#MAX_MULTIPART_PARTS}
     * @param completionToken opaque provider completion coordinate: etag, block id, or offset token
     * @throws IllegalArgumentException when either argument is outside its supported bounds
     */
    public MultipartPart(final int partNumber, final String completionToken) {
        if (partNumber < 1 || partNumber > ObjectStoreAccessor.MAX_MULTIPART_PARTS) {
            throw new IllegalArgumentException("partNumber is outside the supported range");
        }
        if (completionToken == null || completionToken.isBlank() ||
                completionToken.length() > MAX_COMPLETION_TOKEN_LENGTH ||
                containsUnsafeCharacter(completionToken))
        {
            throw new IllegalArgumentException(
                    "completionToken must be non-blank, bounded, and contain no controls");
        }
        this.partNumber = partNumber;
        this.completionToken = completionToken;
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
     * Returns the opaque provider coordinate needed to complete the upload.
     *
     * @return the opaque provider completion token
     */
    public String getCompletionToken() {
        return completionToken;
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
        return partNumber == that.partNumber && completionToken.equals(that.completionToken);
    }

    @Override
    public int hashCode() {
        return Objects.hash(partNumber, completionToken);
    }

    @Override
    public String toString() {
        return "MultipartPart{partNumber=" + partNumber + ", completionToken='[REDACTED]'}";
    }

    private static boolean containsUnsafeCharacter(final String value) {
        return value.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT);
    }
}
