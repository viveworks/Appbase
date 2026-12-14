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

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * The neutral fake every real leaf's {@code ObjectStoreAccessorContractTest} extension also
 * runs against (Plan: "each concern starts with a neutral fake and shared contract"). Backed by
 * an in-memory map -- never wired in a real deployment profile.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class InMemoryObjectStoreAccessor implements ObjectStoreAccessor {

    private final Map<String, StoredObject> objects = new ConcurrentHashMap<>();

    @Override
    public Mono<Void> put(final String op, final String key, final Flux<ByteBuffer> content) {
        return put(op, key, content, PutCondition.always());
    }

    @Override
    public Mono<Void> put(
            final String op, final String key, final Flux<ByteBuffer> content, final PutCondition condition)
    {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
        AppbaseUtil.notNull(content, "content");
        AppbaseUtil.notNull(condition, "condition");
        return content
                .collect(ByteArrayOutputStream::new, (out, buffer) -> {
                    final byte[] bytes = new byte[buffer.remaining()];
                    buffer.get(bytes);
                    out.write(bytes, 0, bytes.length);
                })
                .flatMap(out -> {
                    final byte[] bytes = out.toByteArray();
                    final StoredObject candidate = new StoredObject(bytes, etagOf(bytes), Instant.now());
                    final AtomicBoolean preconditionFailed = new AtomicBoolean(false);
                    objects.compute(key, (ignoredKey, existing) -> {
                        if (condition.isIfAbsent() && existing != null) {
                            preconditionFailed.set(true);
                            return existing;
                        }
                        if (condition.getExpectedEtag().isPresent() &&
                                (existing == null || !existing.getEtag().equals(condition.getExpectedEtag().get())))
                        {
                            preconditionFailed.set(true);
                            return existing;
                        }
                        return candidate;
                    });
                    if (preconditionFailed.get()) {
                        return Mono.<Void>error(ObjectStoreException.preconditionFailed(op, key));
                    }
                    return Mono.empty();
                });
    }

    @Override
    public Mono<InputStream> get(final String op, final String key) {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
        return Mono.defer(() -> {
            final StoredObject stored = objects.get(key);
            if (stored == null) {
                return Mono.error(ObjectStoreException.notFound(op, key));
            }
            return Mono.just(new ByteArrayInputStream(stored.getContent()));
        });
    }

    @Override
    public Mono<InputStream> get(final String op, final String key, final ByteRange range) {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
        AppbaseUtil.notNull(range, "range");
        return Mono.defer(() -> {
            final StoredObject stored = objects.get(key);
            if (stored == null) {
                return Mono.error(ObjectStoreException.notFound(op, key));
            }
            final long contentLength = stored.getContent().length;
            final long start = range.getStart();
            final long end = range.getEnd().orElse(contentLength - 1L);
            if (start >= contentLength) {
                return Mono.error(ObjectStoreException.rangeOutOfBounds(op, key, contentLength, start));
            }
            final long clampedEnd = Math.min(end, contentLength - 1);
            return Mono.just(new ByteArrayInputStream(
                    Arrays.copyOfRange(stored.getContent(), (int) start, (int) clampedEnd + 1)));
        });
    }

    @Override
    public Mono<ListPage> listPage(
            final String op, final String prefix, final Optional<ListCursor> cursor, final int pageSize)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(prefix, "prefix");
        AppbaseUtil.notNull(cursor, "cursor");
        if (pageSize < 1 || pageSize > ObjectStoreAccessor.MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                    "pageSize must be between 1 and " + ObjectStoreAccessor.MAX_PAGE_SIZE + " inclusive: " + pageSize);
        }
        return Mono.defer(() -> {
            final List<Map.Entry<String, StoredObject>> sortedMatchingEntries = objects.entrySet().stream()
                    .filter(entry -> entry.getKey().startsWith(prefix))
                    .sorted(Map.Entry.comparingByKey())
                    .collect(Collectors.toList());
            final String resumeAfter = cursor.map(ListCursor::getToken).orElse(null);
            final List<Map.Entry<String, StoredObject>> remainingEntries = resumeAfter == null ?
                    sortedMatchingEntries :
                    sortedMatchingEntries.stream()
                            .filter(entry -> entry.getKey().compareTo(resumeAfter) > 0)
                            .collect(Collectors.toList());
            final List<Map.Entry<String, StoredObject>> pageEntries = remainingEntries.stream()
                    .limit(pageSize)
                    .collect(Collectors.toList());
            final List<Blob> blobs = pageEntries.stream()
                    .map(entry -> new Blob(
                            entry.getKey(),
                            entry.getValue().getContent().length,
                            entry.getValue().getEtag(),
                            Optional.empty(),
                            entry.getValue().getLastModified()))
                    .collect(Collectors.toList());
            final Optional<ListCursor> nextCursor = pageEntries.size() < remainingEntries.size() ?
                    Optional.of(ListCursor.of(pageEntries.get(pageEntries.size() - 1).getKey())) :
                    Optional.empty();
            return Mono.just(new ListPage(blobs, nextCursor));
        });
    }

    @Override
    public Flux<Blob> list(final String op, final String prefix) {
        return listPage(op, prefix, Optional.empty(), ObjectStoreAccessor.MAX_PAGE_SIZE)
                .expand(page -> page.getNextCursor()
                        .map(next -> listPage(
                                op, prefix, Optional.of(next), ObjectStoreAccessor.MAX_PAGE_SIZE))
                        .orElseGet(Mono::empty))
                .concatMap(page -> Flux.fromIterable(page.getBlobs()));
    }

    @Override
    public Mono<Void> delete(final String op, final String key) {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
        return Mono.fromRunnable(() -> objects.remove(key));
    }

    private static String etagOf(final byte[] content) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (final NoSuchAlgorithmException noSuchAlgorithm) {
            throw new IllegalStateException("SHA-256 must always be available", noSuchAlgorithm);
        }
    }

    private static final class StoredObject {

        private final byte[] content;
        private final String etag;
        private final Instant lastModified;

        StoredObject(final byte[] content, final String etag, final Instant lastModified) {
            this.content = content;
            this.etag = etag;
            this.lastModified = lastModified;
        }

        byte[] getContent() {
            return content;
        }

        String getEtag() {
            return etag;
        }

        Instant getLastModified() {
            return lastModified;
        }
    }

}
