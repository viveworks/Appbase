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

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Provider-neutral object-store SPI (architecture doc §2.1): one leaf per provider
 * (S3/GCS/Azure Blob), identical behavior and identical failure modes, so switching a
 * deployment's object-store leaf is a dependency/config change, never a caller-code change.
 *
 * <p>{@code put}'s {@code content} is a {@link Flux} (a streaming, backpressure-aware upload
 * source, not a blocking one) deliberately matching how every provider's own async SDK accepts
 * upload bodies (S3 {@code AsyncRequestBody}, GCS's resumable upload stream, Azure Blob's
 * {@code BinaryData}/Flux upload overloads). {@code get}'s {@code Mono<InputStream>} matches
 * architecture doc §2.1's own interface-shape table exactly -- it is the same "reactive handle
 * onto a blocking resource" pattern {@code AbstractReactiveAccessor.monoFromBlocking} already
 * documents elsewhere in Appbase: the {@link InputStream} itself is read synchronously once
 * obtained, same as any other JDK stream, but obtaining it (opening the connection, resolving
 * ranges/conditions) is the part this SPI makes reactive.
 *
 * <p>Conditional/versioned put, cursor pagination, and multipart begin/part/complete/abort are
 * provider-neutral contracts. Multipart content stays invisible until atomic completion;
 * cancelling a part subscription aborts its upload so provider-side parts are not orphaned.
 *
 * <p>Every {@code op} argument below is held to
 * {@link com.viveworks.appbase.client.cloud.core.SafeIdentifiers#SAFE_IDENTIFIER} (round-3
 * review follow-up: {@code op} was previously unbounded despite reaching every failure's
 * message verbatim) -- every real call site already passes a short literal like {@code "put"},
 * so this closes a real gap without narrowing anything a real caller needs.
 *
 * <p>Every {@code key} argument below is held to {@link ObjectKeys#requireValid(String)}'s bound
 * (round-2 review follow-up): at most 1024 characters, no control characters, matching every
 * real provider's own key-name limit. This is a shape bound, not a secret-detection control --
 * a key can still coincidentally be a printable, bounded secret -- but every leaf (this module's
 * in-memory fake included, and every future AWS/GCS/Azure leaf) is held to the same bound, so
 * the SPI's failure behavior for a malformed key is identical regardless of which leaf is wired
 * in, enforced by {@code ObjectStoreAccessorContractTest}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface ObjectStoreAccessor extends AutoCloseable {

    /**
     * The most blobs {@link #listPage} may return in one page, and the page size {@link #list}
     * uses internally. S3's {@code ListObjectsV2} hard-caps {@code MaxKeys} at this same value
     * regardless of what is requested; this SPI holds every leaf to the same bound rather than
     * letting leaves silently diverge on how large a page can get.
     */
    int MAX_PAGE_SIZE = 1000;

    /** Provider-neutral upper bound shared by S3, GCS, and Azure multipart leaves. */
    int MAX_MULTIPART_PARTS = 10000;

    /** Portable minimum bytes required in every completed non-final multipart part. */
    int MIN_MULTIPART_NON_FINAL_PART_BYTES = 5 * 1024 * 1024;

    /** Portable maximum bytes accepted in one multipart part. */
    int MAX_MULTIPART_PART_BYTES = 8 * 1024 * 1024;

    /** Portable maximum bytes retained by one multipart object before completion. */
    int MAX_MULTIPART_OBJECT_BYTES = 64 * 1024 * 1024;

    /** Portable maximum simultaneously buffering part publishers per accessor. */
    int MAX_CONCURRENT_MULTIPART_PART_UPLOADS = 16;

    /**
     * Streams {@code content} to {@code key}, overwriting whatever was there, unconditionally
     * (equivalent to {@link #put(String, String, Flux, PutCondition)} with {@link
     * PutCondition#always()}).
     *
     * @param op operation name, for metrics/tracing/failure reporting (same convention as every
     *           reactive accessor's own {@code op} argument)
     * @param key the object key
     * @param content the upload body
     * @return completes once the write is durable
     */
    Mono<Void> put(String op, String key, Flux<ByteBuffer> content);

    /**
     * Streams {@code content} to {@code key}, only if {@code condition} holds -- fails with
     * {@link ObjectStoreException} (never partially writes, never overwrites) if it does not.
     * The default preserves source and binary compatibility for implementations of the original
     * SPI: it delegates {@link PutCondition#always()} to the original three-argument method and
     * rejects other conditions. Implementations advertising conditional writes override this
     * method with one atomic provider operation.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param key the object key
     * @param content the upload body
     * @param condition the precondition the write must satisfy
     * @return completes once the write is durable
     * @throws IllegalArgumentException when {@code condition} is {@code null}
     * @throws UnsupportedOperationException when a legacy implementation has not added
     *         conditional-write support and {@code condition} is not {@link PutCondition#always()}
     */
    default Mono<Void> put(
            final String op, final String key, final Flux<ByteBuffer> content, final PutCondition condition)
    {
        if (condition == null) {
            throw new IllegalArgumentException("condition must not be null");
        }
        if (PutCondition.always().equals(condition)) {
            return put(op, key, content);
        }
        return Mono.error(new UnsupportedOperationException(
                "This object-store implementation does not support conditional put"));
    }

    /**
     * The whole object's content, from the start.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param key the object key
     * @return the object's content stream
     */
    Mono<InputStream> get(String op, String key);

    /**
     * Only the bytes in {@code range}. {@code range}'s offsets are {@code long} precisely so a
     * leaf never has to narrow them before it has first checked them against the real object's
     * length (round-3 review follow-up, M1: this fake previously narrowed to {@code int} before
     * checking, so a start past {@link Integer#MAX_VALUE} silently wrapped instead of failing
     * cleanly) -- every leaf must reject an out-of-bounds {@code range} with
     * {@link ObjectStoreException}, never let a raw {@code long}-to-{@code int} narrowing bug
     * surface as an unrelated exception type, enforced by
     * {@code ObjectStoreAccessorContractTest}'s own {@code Integer.MAX_VALUE} boundary tests.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param key the object key
     * @param range the byte range to read
     * @return the requested byte range's content stream
     */
    Mono<InputStream> get(String op, String key, ByteRange range);

    /**
     * One page of the {@link Blob}s whose key starts with {@code prefix}, continuation-token
     * based the same way every real provider's own list API already works (S3 {@code
     * ContinuationToken}/{@code NextContinuationToken}, GCS {@code pageToken}, Azure Blob
     * {@code continuationToken}) -- so a caller that needs to pause and resume a listing
     * (checkpointed sync jobs, a paginated UI) can do so across calls, which handing back a
     * single unbounded {@link Flux} cannot express: a {@code Flux} can be backpressured within
     * one subscription, but gives the caller nothing serializable to resume from in a later one.
     * The default is a compatibility adapter for implementations of the original SPI: it sorts
     * their existing {@link #list} result and uses the last key as its bounded cursor. Provider
     * leaves override this method to use their native continuation token.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param prefix the key prefix to list
     * @param cursor where to resume from; empty starts from the beginning
     * @param pageSize the most blobs this page may contain, 1 to {@link #MAX_PAGE_SIZE} inclusive
     * @return one page of matching blobs plus the cursor to request the next page, if any
     * @throws IllegalArgumentException if {@code pageSize} is outside {@code [1, MAX_PAGE_SIZE]}
     */
    default Mono<ListPage> listPage(
            final String op, final String prefix, final Optional<ListCursor> cursor, final int pageSize)
    {
        if (cursor == null) {
            throw new IllegalArgumentException("cursor must not be null");
        }
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                    "pageSize must be between 1 and " + MAX_PAGE_SIZE + " inclusive: " + pageSize);
        }
        return list(op, prefix)
                .sort(Comparator.comparing(Blob::getKey))
                .filter(blob -> cursor.map(value -> blob.getKey().compareTo(value.getToken()) > 0).orElse(true))
                .take((long) pageSize + 1L)
                .collectList()
                .map(remaining -> legacyPage(remaining, pageSize));
    }

    /**
     * Every {@link Blob} whose key starts with {@code prefix}. This original SPI method remains
     * abstract so source and binary implementations compiled before pagination continue to
     * satisfy the same contract unchanged. New implementations may assemble it by repeatedly
     * calling their native {@link #listPage} implementation.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param prefix the key prefix to list
     * @return the matching blobs
     */
    Flux<Blob> list(String op, String prefix);

    /**
     * Idempotent: deleting a key that does not exist still completes successfully.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param key the object key to delete
     * @return completes once the delete is durable
     */
    Mono<Void> delete(String op, String key);

    /**
     * Begins an upload whose object remains invisible until {@link #completeMultipartUpload}.
     * The default preserves compatibility for legacy implementations and reports the capability
     * as unsupported; multipart-capable implementations override all four multipart methods.
     *
     * @param op operation name
     * @param key destination object key
     * @param condition condition evaluated atomically when the upload completes
     * @return the opaque upload handle
     */
    default Mono<MultipartUpload> beginMultipartUpload(
            final String op, final String key, final PutCondition condition)
    {
        return Mono.error(new UnsupportedOperationException(
                "This object-store implementation does not support multipart upload"));
    }

    /**
     * Streams one numbered part with bounded upstream demand. The returned receipt carries an
     * opaque provider completion coordinate: an S3 etag, Azure block id, or GCS committed-offset
     * token. Cancelling or failing the subscription starts abort, cancels/drains every in-flight
     * part, and permanently rejects late success; {@link #abortMultipartUpload} does not complete
     * until that drain has reached a terminal state.
     *
     * @param op operation name
     * @param upload upload handle
     * @param partNumber part number, 1 to {@link #MAX_MULTIPART_PARTS}
     * @param content backpressure-aware part content
     * @return the provider-neutral receipt required for completion
     */
    default Mono<MultipartPart> uploadPart(
            final String op,
            final MultipartUpload upload,
            final int partNumber,
            final Flux<ByteBuffer> content)
    {
        return Mono.error(new UnsupportedOperationException(
                "This object-store implementation does not support multipart upload"));
    }

    /**
     * Atomically publishes uploaded parts in strictly increasing part-number order.
     *
     * @param op operation name
     * @param upload upload handle
     * @param parts non-empty provider receipts in strictly increasing order
     * @return completes once the assembled object is durable
     */
    default Mono<Void> completeMultipartUpload(
            final String op, final MultipartUpload upload, final List<MultipartPart> parts)
    {
        return Mono.error(new UnsupportedOperationException(
                "This object-store implementation does not support multipart upload"));
    }

    /**
     * Idempotently aborts an upload and releases its uploaded parts. Completion means every
     * in-flight part has been cancelled/drained and no late part success can be accepted.
     *
     * @param op operation name
     * @param upload upload handle
     * @return completes when the session is absent
     */
    default Mono<Void> abortMultipartUpload(final String op, final MultipartUpload upload) {
        return Mono.error(new UnsupportedOperationException(
                "This object-store implementation does not support multipart upload"));
    }

    /**
     * Releases client resources and aborts/drains every active multipart session. The default
     * preserves compatibility for legacy implementations that own no multipart resources.
     */
    @Override
    default void close() {
        // Legacy accessors own no multipart session lifecycle.
    }

    private static ListPage legacyPage(final List<Blob> remaining, final int pageSize) {
        final List<Blob> page = remaining.stream().limit(pageSize).collect(Collectors.toList());
        final Optional<ListCursor> nextCursor = page.size() < remaining.size() ?
                Optional.of(ListCursor.of(page.get(page.size() - 1).getKey())) : Optional.empty();
        return new ListPage(page, nextCursor);
    }
}
