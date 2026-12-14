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
import java.util.Optional;

/**
 * A precondition for {@link ObjectStoreAccessor#put(String, String, reactor.core.publisher.Flux,
 * PutCondition)}, mirroring the conditional-write primitive every provider this SPI targets
 * already exposes (S3's {@code If-Match}/{@code If-None-Match: *} conditional PUT, GCS's
 * {@code ifGenerationMatch}/{@code ifGenerationMatch(0)}, Azure Blob's {@code If-Match}/
 * {@code If-None-Match} access conditions) -- one shape instead of three provider-specific ones,
 * same as {@link ByteRange} does for ranged reads.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class PutCondition {

    /**
     * Maximum provider etag length accepted at the public boundary. This accommodates quoted,
     * multipart, and provider-specific etags while preventing an unbounded caller value from
     * becoming retained condition state.
     */
    public static final int MAX_ETAG_LENGTH = 1024;

    private enum Kind { ALWAYS, IF_MATCH, IF_ABSENT }

    private static final PutCondition ALWAYS = new PutCondition(Kind.ALWAYS, Optional.empty());
    private static final PutCondition IF_ABSENT = new PutCondition(Kind.IF_ABSENT, Optional.empty());

    private final Kind kind;
    private final Optional<String> expectedEtag;

    private PutCondition(final Kind kind, final Optional<String> expectedEtag) {
        this.kind = kind;
        this.expectedEtag = expectedEtag;
    }

    /**
     * No precondition: overwrite whatever is there, same behavior as the unconditional
     * {@code put} overload.
     *
     * @return a new {@link PutCondition}
     */
    public static PutCondition always() {
        return ALWAYS;
    }

    /**
     * Write only if the key's current object has exactly this etag -- fails with {@link
     * ObjectStoreException} (never overwrites) if the key is absent or its etag differs.
     *
     * @param etag the expected current etag; never blank, at most {@link #MAX_ETAG_LENGTH}
     *             characters, and free of control or Unicode format characters
     * @return a new {@link PutCondition}
     * @throws IllegalArgumentException if {@code etag} violates the documented bounds
     */
    public static PutCondition ifMatch(final String etag) {
        if (etag == null || etag.isBlank() || etag.length() > MAX_ETAG_LENGTH) {
            throw new IllegalArgumentException(
                    "etag must be non-blank and at most " + MAX_ETAG_LENGTH + " characters");
        }
        if (containsUnsafeCharacter(etag)) {
            throw new IllegalArgumentException("etag must not contain control or Unicode format characters");
        }
        return new PutCondition(Kind.IF_MATCH, Optional.of(etag));
    }

    /**
     * Write only if the key does not already exist -- a create-only put, fails with {@link
     * ObjectStoreException} (never overwrites) if the key is already present.
     *
     * @return a new {@link PutCondition}
     */
    public static PutCondition ifAbsent() {
        return IF_ABSENT;
    }

    public boolean isIfAbsent() {
        return kind == Kind.IF_ABSENT;
    }

    /**
     * The etag {@link #ifMatch(String)} requires.
     *
     * @return the expected etag, empty for {@link #always()} and {@link #ifAbsent()}
     */
    public Optional<String> getExpectedEtag() {
        return expectedEtag;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PutCondition)) {
            return false;
        }
        final PutCondition that = (PutCondition) o;
        return kind == that.kind && expectedEtag.equals(that.expectedEtag);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, expectedEtag);
    }

    @Override
    public String toString() {
        final String etagState = expectedEtag.isPresent() ? "<redacted>" : "<empty>";
        return "PutCondition{kind=" + kind + ", expectedEtag=" + etagState + '}';
    }

    private static boolean containsUnsafeCharacter(final String value) {
        return value.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT);
    }
}
