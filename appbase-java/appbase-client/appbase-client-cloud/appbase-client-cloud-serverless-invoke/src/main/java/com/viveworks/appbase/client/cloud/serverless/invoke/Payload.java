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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Bounded request body, allow-listed content metadata, and an optional caller idempotency key
 * for one {@code invoke(FunctionRef, Payload)} call.
 *
 * <p>{@link #MAX_BODY_BYTES} is a provisional NEUTRAL ceiling, not any one provider's real limit:
 * it is the most restrictive of the three leaves' own synchronous payload limits (AWS Lambda's
 * synchronous request/response limit), chosen so a body this type rejects would have been
 * rejected by every provider anyway. A leaf's own real, mode/generation-specific limits (Spec
 * AC3: "provider-limit failures are validated before unsafe or wasteful calls where limits are
 * knowable") are each leaf's own task (N02-N04) and can be, and are expected to be, stricter than
 * this ceiling -- this type does not claim to know any provider's actual limit.
 *
 * <p>Metadata is a genuinely bounded, allow-listed model, not a generic identifier-shaped map:
 * a key must normalize (trimmed, lower-cased) to one of the finite {@link #ALLOWED_METADATA_KEYS}
 * -- an unknown key, or a second key that normalizes to one already present, fails closed. Entry
 * count is therefore bounded by construction to {@link #ALLOWED_METADATA_KEYS}'s own size: no
 * runtime check can be bypassed because no larger map can ever satisfy the allow-list. Each value
 * is bounded in length ({@link #MAX_METADATA_VALUE_LENGTH}) but not charset-restricted the same
 * way a key is, since a legitimate value (e.g. a content-type string) routinely contains
 * characters {@link SafeIdentifiers} excludes; the aggregate UTF-8-encoded size of every
 * normalized key plus its value is separately bounded by {@link #MAX_METADATA_TOTAL_BYTES} --
 * independent of, and strictly tighter than, what the per-value bound alone would allow for
 * several near-maximum multi-byte values at once. Neither the body nor any metadata value is
 * ever echoed into a generated exception message or this type's own {@link #toString()}, since
 * either may carry caller data this type has no basis to call safe to log.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class Payload {

    /** Provisional neutral ceiling; see class javadoc. 6 MiB, matching AWS Lambda's synchronous invoke limit. */
    public static final int MAX_BODY_BYTES = 6 * 1024 * 1024;

    /**
     * The finite set of neutral content-metadata keys this type accepts, already normalized
     * (lower-case). No other key, however shaped, can ever be stored -- see class javadoc.
     */
    public static final Set<String> ALLOWED_METADATA_KEYS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("content-type", "content-encoding", "correlation-id")));

    /** Bound on one metadata value's length. */
    public static final int MAX_METADATA_VALUE_LENGTH = 256;

    /** Bound on the aggregate UTF-8-encoded size of every normalized metadata key plus its value, combined. */
    public static final int MAX_METADATA_TOTAL_BYTES = 512;

    private final byte[] body;
    private final Map<String, String> metadata;
    private final String idempotencyKey;

    public Payload(final byte[] body, final Map<String, String> metadata, final String idempotencyKey) {
        AppbaseUtil.notNull(body, "body");
        if (body.length > MAX_BODY_BYTES) {
            throw new IllegalArgumentException(
                    "payload body of " + body.length + " bytes exceeds the neutral ceiling of " + MAX_BODY_BYTES +
                            " bytes");
        }
        this.body = body.clone();
        AppbaseUtil.notNull(metadata, "metadata");
        final Map<String, String> validated = new LinkedHashMap<>();
        long totalBytes = 0;
        for (final Map.Entry<String, String> entry : metadata.entrySet()) {
            final String rawKey = AppbaseUtil.notNull(entry.getKey(), "metadata key");
            final String key = rawKey.trim().toLowerCase(Locale.ROOT);
            if (!ALLOWED_METADATA_KEYS.contains(key)) {
                throw new IllegalArgumentException(
                        "metadata key '" + key + "' is not one of the allow-listed keys " + ALLOWED_METADATA_KEYS);
            }
            if (validated.containsKey(key)) {
                throw new IllegalArgumentException(
                        "duplicate metadata key '" + key + "' after normalization (trim + lower-case)");
            }
            final String value = AppbaseUtil.notNull(entry.getValue(), "metadata value for '" + key + "'");
            if (value.length() > MAX_METADATA_VALUE_LENGTH) {
                throw new IllegalArgumentException(
                        "metadata value for '" + key + "' exceeds " + MAX_METADATA_VALUE_LENGTH + " characters");
            }
            totalBytes += key.getBytes(StandardCharsets.UTF_8).length + value.getBytes(StandardCharsets.UTF_8).length;
            validated.put(key, value);
        }
        if (totalBytes > MAX_METADATA_TOTAL_BYTES) {
            throw new IllegalArgumentException(
                    "aggregate metadata size of " + totalBytes + " bytes exceeds " + MAX_METADATA_TOTAL_BYTES + " bytes");
        }
        this.metadata = Collections.unmodifiableMap(validated);
        this.idempotencyKey = idempotencyKey == null ? null : SafeIdentifiers.require(idempotencyKey, "idempotencyKey");
    }

    /**
     * Returns the request body.
     *
     * @return a defensive copy of the request body
     */
    public byte[] getBody() {
        return body.clone();
    }

    public Map<String, String> getMetadata() {
        return metadata;
    }

    public Optional<String> getIdempotencyKey() {
        return Optional.ofNullable(idempotencyKey);
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Payload)) {
            return false;
        }
        final Payload that = (Payload) o;
        return Arrays.equals(body, that.body) &&
                metadata.equals(that.metadata) &&
                Objects.equals(idempotencyKey, that.idempotencyKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(body), metadata, idempotencyKey);
    }

    /** Never includes the body or any metadata value: both may carry caller data this type cannot call safe to log. */
    @Override
    public String toString() {
        return "Payload{" +
                "bodyLength=" + body.length +
                ", metadataKeys=" + metadata.keySet() +
                ", hasIdempotencyKey=" + (idempotencyKey != null) +
                '}';
    }
}
