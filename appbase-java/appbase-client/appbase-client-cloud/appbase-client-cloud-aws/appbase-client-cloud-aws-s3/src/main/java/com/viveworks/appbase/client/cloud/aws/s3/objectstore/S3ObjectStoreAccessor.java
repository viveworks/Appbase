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

package com.viveworks.appbase.client.cloud.aws.s3.objectstore;

import com.viveworks.appbase.client.cloud.aws.s3.accessor.reactive.ReactiveS3Accessor;
import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.storage.objectstore.Blob;
import com.viveworks.appbase.client.cloud.storage.objectstore.ByteRange;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListCursor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListPage;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectKeys;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreException;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * AWS S3 compatibility adapter for the provider-neutral object-store SPI. It deliberately reuses
 * the existing pooled {@link ReactiveS3Accessor}: client acquisition, timeout/retry, metrics,
 * tracing, exception-store reporting, and integration-service cleanup stay on the established S3
 * path instead of being duplicated in a second AWS leaf.
 *
 * <p>This bounded adapter increment covers streaming put, full/ranged get, native continuation-
 * token pagination/list, and idempotent delete. Conditional put and multipart retain the neutral
 * SPI's explicit unsupported defaults until their native S3 operations land in a later N02
 * increment.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class S3ObjectStoreAccessor implements ObjectStoreAccessor {

    private static final int HTTP_CONFLICT = 409;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_PRECONDITION_FAILED = 412;

    private final ReactiveS3Accessor delegate;
    private final String bucket;

    /**
     * Create an adapter scoped to one S3 bucket.
     *
     * @param delegate existing pooled reactive S3 accessor
     * @param bucket non-blank S3 bucket name
     */
    public S3ObjectStoreAccessor(final ReactiveS3Accessor delegate, final String bucket) {
        this.delegate = AppbaseUtil.notNull(delegate, "delegate");
        this.bucket = AppbaseUtil.notBlank(bucket, "bucket").toString();
    }

    @Override
    public Mono<Void> put(final String op, final String key, final Flux<ByteBuffer> content) {
        validateCall(op, key);
        AppbaseUtil.notNull(content, "content");
        return delegate.writeObject(op, bucket, key, content)
                .then()
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<Void> put(
            final String op,
            final String key,
            final Flux<ByteBuffer> content,
            final PutCondition condition)
    {
        validateCall(op, key);
        AppbaseUtil.notNull(content, "content");
        if (condition == null) {
            throw new IllegalArgumentException("condition must not be null");
        }
        if (PutCondition.always().equals(condition)) {
            return put(op, key, content);
        }
        final Mono<String> write = condition.isIfAbsent()
                ? delegate.writeObjectIfAbsent(op, bucket, key, content)
                : delegate.writeObjectIfMatch(
                        op, bucket, key, content, condition.getExpectedEtag().orElseThrow());
        return write.then()
                .onErrorMap(failure -> mapConditionalPutFailure(op, key, failure));
    }

    @Override
    public Mono<InputStream> get(final String op, final String key) {
        validateCall(op, key);
        return delegate.readObjectAsBytes(op, bucket, key)
                .map(bytes -> (InputStream) new ByteArrayInputStream(bytes))
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<InputStream> get(final String op, final String key, final ByteRange range) {
        validateCall(op, key);
        AppbaseUtil.notNull(range, "range");
        return delegate.readObjectRangeAsBytes(op, bucket, key, rangeHeader(range))
                .map(bytes -> (InputStream) new ByteArrayInputStream(bytes))
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<ListPage> listPage(
            final String op, final String prefix, final Optional<ListCursor> cursor, final int pageSize)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(prefix, "prefix");
        AppbaseUtil.notNull(cursor, "cursor");
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                    "pageSize must be between 1 and " + MAX_PAGE_SIZE + " inclusive: " + pageSize);
        }
        return delegate.listObjectsPage(
                        op,
                        bucket,
                        prefix,
                        cursor.map(ListCursor::getToken).orElse(null),
                        pageSize)
                .map(S3ObjectStoreAccessor::toListPage)
                .onErrorMap(failure -> mapFailure(op, prefix, failure));
    }

    @Override
    public Flux<Blob> list(final String op, final String prefix) {
        return listPage(op, prefix, Optional.empty(), MAX_PAGE_SIZE)
                .expand(page -> page.getNextCursor()
                        .map(next -> listPage(op, prefix, Optional.of(next), MAX_PAGE_SIZE))
                        .orElseGet(Mono::empty))
                .concatMap(page -> Flux.fromIterable(page.getBlobs()));
    }

    @Override
    public Mono<Void> delete(final String op, final String key) {
        validateCall(op, key);
        return delegate.deleteObject(op, bucket, key)
                .then()
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    /** The pooled delegate owns each borrowed client's lifecycle; this adapter holds none. */
    @Override
    public void close() {
        // No adapter-owned resource.
    }

    private static void validateCall(final String op, final String key) {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
    }

    private static String rangeHeader(final ByteRange range) {
        return "bytes=" + range.getStart() + '-' +
                (range.getEnd().isPresent() ? Long.toString(range.getEnd().getAsLong()) : "");
    }

    private static ListPage toListPage(final ListObjectsV2Response response) {
        final List<Blob> blobs = response.contents().stream()
                .map(value -> new Blob(
                        value.key(),
                        value.size(),
                        value.eTag(),
                        Optional.empty(),
                        value.lastModified()))
                .collect(Collectors.toList());
        return new ListPage(
                blobs,
                Optional.ofNullable(response.nextContinuationToken()).map(ListCursor::of));
    }

    private static Throwable mapFailure(final String op, final String key, final Throwable failure) {
        if (failure instanceof ObjectStoreException) {
            return failure;
        }
        final S3Exception s3Failure = findS3Failure(failure);
        if (s3Failure != null && s3Failure.statusCode() == HTTP_NOT_FOUND) {
            return ObjectStoreException.notFound(op, key);
        }
        return ObjectStoreException.operationFailed(op, key, failure);
    }

    private static Throwable mapConditionalPutFailure(
            final String op, final String key, final Throwable failure)
    {
        if (failure instanceof ObjectStoreException) {
            return failure;
        }
        final S3Exception s3Failure = findS3Failure(failure);
        if (s3Failure != null && isPreconditionRejection(s3Failure.statusCode())) {
            return ObjectStoreException.preconditionFailed(op, key);
        }
        return mapFailure(op, key, failure);
    }

    private static boolean isPreconditionRejection(final int statusCode) {
        return statusCode == HTTP_NOT_FOUND ||
                statusCode == HTTP_CONFLICT ||
                statusCode == HTTP_PRECONDITION_FAILED;
    }

    private static S3Exception findS3Failure(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof S3Exception) {
                return (S3Exception) current;
            }
            current = current.getCause();
        }
        return null;
    }
}
