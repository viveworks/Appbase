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
import java.util.OptionalLong;

/**
 * An inclusive byte range for {@link ObjectStoreAccessor#get(String, String, ByteRange)},
 * mirroring HTTP's {@code Range: bytes=start-end} semantics (every provider this SPI targets
 * implements ranged reads this way under the hood -- S3/GCS/Azure Blob all accept an HTTP byte
 * range). {@code end} absent means "to the end of the object."
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ByteRange {

    private final long start;
    private final OptionalLong end;

    private ByteRange(final long start, final OptionalLong end) {
        if (start < 0) {
            throw new IllegalArgumentException("start must not be negative: " + start);
        }
        if (end.isPresent() && end.getAsLong() < start) {
            throw new IllegalArgumentException("end (" + end.getAsLong() + ") must not be before start (" + start + ")");
        }
        this.start = start;
        this.end = end;
    }

    /**
     * From {@code start} (inclusive) to the end of the object.
     *
     * @param start the inclusive start offset
     * @return a new {@link ByteRange}
     */
    public static ByteRange from(final long start) {
        return new ByteRange(start, OptionalLong.empty());
    }

    /**
     * From {@code start} to {@code end}, both inclusive.
     *
     * @param start the inclusive start offset
     * @param end the inclusive end offset
     * @return a new {@link ByteRange}
     */
    public static ByteRange of(final long start, final long end) {
        return new ByteRange(start, OptionalLong.of(end));
    }

    public long getStart() {
        return start;
    }

    public OptionalLong getEnd() {
        return end;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ByteRange)) {
            return false;
        }
        final ByteRange that = (ByteRange) o;
        return start == that.start && end.equals(that.end);
    }

    @Override
    public int hashCode() {
        return Objects.hash(start, end);
    }

    @Override
    public String toString() {
        return "ByteRange{start=" + start + ", end=" + end + '}';
    }
}
