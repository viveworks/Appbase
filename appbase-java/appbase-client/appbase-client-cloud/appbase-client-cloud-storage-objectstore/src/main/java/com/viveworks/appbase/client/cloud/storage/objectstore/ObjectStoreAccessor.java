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
import java.util.List;
import java.util.Optional;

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
public interface ObjectStoreAccessor {

    /**
     * The most blobs {@link #listPage} may return in one page, and the page size {@link #list}
     * uses internally. S3's {@code ListObjectsV2} hard-caps {@code MaxKeys} at this same value
     * regardless of what is requested; this SPI holds every leaf to the same bound rather than
     * letting leaves silently diverge on how large a page can get.
     */
    int MAX_PAGE_SIZE = 1000;

    /** Provider-neutral upper bound shared by S3, GCS, and Azure multipart leaves. */
    int MAX_MULTIPART_PARTS = 10000;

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
    default Mono<Void> put(final String op, final String key, final Flux<ByteBuffer> content) {
        return put(op, key, content, PutCondition.always());
    }

    /**
     * Streams {@code content} to {@code key}, only if {@code condition} holds -- fails with
     * {@link ObjectStoreException} (never partially writes, never overwrites) if it does not.
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param key the object key
     * @param content the upload body
     * @param condition the precondition the write must satisfy
     * @return completes once the write is durable
     */
    Mono<Void> put(String op, String key, Flux<ByteBuffer> content, PutCondition condition);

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
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param prefix the key prefix to list
     * @param cursor where to resume from; empty starts from the beginning
     * @param pageSize the most blobs this page may contain, 1 to {@link #MAX_PAGE_SIZE} inclusive
     * @return one page of matching blobs plus the cursor to request the next page, if any
     * @throws IllegalArgumentException if {@code pageSize} is outside {@code [1, MAX_PAGE_SIZE]}
     */
    Mono<ListPage> listPage(String op, String prefix, Optional<ListCursor> cursor, int pageSize);

    /**
     * Every {@link Blob} whose key starts with {@code prefix}, assembled by paginating through
     * {@link #listPage} at {@link #MAX_PAGE_SIZE} until its cursor is exhausted (equivalent to
     * {@link #listPage} called repeatedly and its pages' blobs concatenated).
     *
     * @param op operation name, for metrics/tracing/failure reporting
     * @param prefix the key prefix to list
     * @return the matching blobs
     */
    default Flux<Blob> list(final String op, final String prefix) {
        return listPage(op, prefix, Optional.empty(), MAX_PAGE_SIZE)
                .expand(page -> page.getNextCursor()
                        .map(next -> listPage(op, prefix, Optional.of(next), MAX_PAGE_SIZE))
                        .orElseGet(Mono::empty))
                .concatMap(page -> Flux.fromIterable(page.getBlobs()));
    }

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
     *
     * @param op operation name
     * @param key destination object key
     * @param condition condition evaluated atomically when the upload completes
     * @return the opaque upload handle
     */
    Mono<MultipartUpload> beginMultipartUpload(String op, String key, PutCondition condition);

    /**
     * Streams one numbered part. Cancelling the subscription aborts the whole upload.
     *
     * @param op operation name
     * @param upload upload handle
     * @param partNumber part number, 1 to {@link #MAX_MULTIPART_PARTS}
     * @param content backpressure-aware part content
     * @return the provider receipt required for completion
     */
    Mono<MultipartPart> uploadPart(String op, MultipartUpload upload, int partNumber, Flux<ByteBuffer> content);

    /**
     * Atomically publishes uploaded parts in strictly increasing part-number order.
     *
     * @param op operation name
     * @param upload upload handle
     * @param parts non-empty provider receipts in strictly increasing order
     * @return completes once the assembled object is durable
     */
    Mono<Void> completeMultipartUpload(String op, MultipartUpload upload, List<MultipartPart> parts);

    /**
     * Idempotently aborts an upload and releases its uploaded parts.
     *
     * @param op operation name
     * @param upload upload handle
     * @return completes when the session is absent
     */
    Mono<Void> abortMultipartUpload(String op, MultipartUpload upload);
}
