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

import com.viveworks.appbase.client.cloud.aws.s3.accessor.S3AccessorException;
import com.viveworks.appbase.client.cloud.aws.s3.accessor.reactive.ReactiveS3Accessor;
import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.storage.objectstore.Blob;
import com.viveworks.appbase.client.cloud.storage.objectstore.ByteRange;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListCursor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListPage;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartPart;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartUpload;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreException;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.async.AsyncRequestBody;
import software.amazon.awssdk.core.async.AsyncResponseTransformer;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * AWS S3 leaf for the provider-neutral {@link ObjectStoreAccessor}. All SDK calls reuse the
 * existing pooled {@link ReactiveS3Accessor}; this adapter owns translation only and does not
 * create credentials, clients, retry policy, metrics, or tracing.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class S3ObjectStoreAccessor implements ObjectStoreAccessor {

    private static final int MAX_KEY_LENGTH = 1024;

    private final String bucket;
    private final ReactiveS3Accessor delegate;
    private final Map<String, PutCondition> multipartConditions = new ConcurrentHashMap<>();

    /**
     * Creates an adapter for one bucket using the existing pooled reactive accessor.
     *
     * @param delegate existing S3 reactive accessor
     * @param bucket bucket name
     */
    public S3ObjectStoreAccessor(final ReactiveS3Accessor delegate, final String bucket) {
        this.delegate = AppbaseUtil.notNull(delegate, "delegate");
        this.bucket = AppbaseUtil.notBlank(bucket, "bucket").toString();
    }

    @Override
    public Mono<Void> put(final String op, final String key, final Flux<ByteBuffer> content) {
        return put(op, key, content, PutCondition.always());
    }

    @Override
    public Mono<Void> put(
            final String op, final String key, final Flux<ByteBuffer> content, final PutCondition condition)
    {
        validate(op, key);
        AppbaseUtil.notNull(content, "content");
        AppbaseUtil.notNull(condition, "condition");
        final PutObjectRequest.Builder request = PutObjectRequest.builder().bucket(bucket).key(key);
        applyCondition(request, condition);
        return mapFailure(op, key, delegate.command(
                op, client -> client.putObject(request.build(), AsyncRequestBody.fromPublisher(content))))
                .then();
    }

    @Override
    public Mono<InputStream> get(final String op, final String key) {
        validate(op, key);
        final GetObjectRequest request = GetObjectRequest.builder().bucket(bucket).key(key).build();
        return mapFailure(op, key, delegate.command(
                op, client -> client.getObject(request, AsyncResponseTransformer.toBytes())))
                .map(ResponseBytes::asByteArray)
                .map(bytes -> (InputStream) new ByteArrayInputStream(bytes));
    }

    @Override
    public Mono<InputStream> get(final String op, final String key, final ByteRange range) {
        validate(op, key);
        AppbaseUtil.notNull(range, "range");
        final String rangeHeader = "bytes=" + range.getStart() +
                (range.getEnd().isPresent() ? "-" + range.getEnd().getAsLong() : "-");
        final GetObjectRequest request = GetObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .range(rangeHeader)
                .build();
        return mapFailure(op, key, delegate.command(
                op, client -> client.getObject(request, AsyncResponseTransformer.toBytes())))
                .map(ResponseBytes::asByteArray)
                .map(bytes -> (InputStream) new ByteArrayInputStream(bytes));
    }

    @Override
    public Mono<ListPage> listPage(
            final String op, final String prefix, final Optional<ListCursor> cursor, final int pageSize)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(prefix, "prefix");
        AppbaseUtil.notNull(cursor, "cursor");
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize is outside the supported range");
        }
        final ListObjectsV2Request request = ListObjectsV2Request.builder()
                .bucket(bucket)
                .prefix(prefix)
                .continuationToken(cursor.map(ListCursor::getToken).orElse(null))
                .maxKeys(pageSize)
                .build();
        return mapFailure(op, prefix, delegate.command(op, client -> client.listObjectsV2(request)))
                .map(this::toPage);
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
        validate(op, key);
        final DeleteObjectRequest request = DeleteObjectRequest.builder().bucket(bucket).key(key).build();
        return mapFailure(op, key, delegate.command(op, client -> client.deleteObject(request))).then();
    }

    @Override
    public Mono<MultipartUpload> beginMultipartUpload(
            final String op, final String key, final PutCondition condition)
    {
        validate(op, key);
        AppbaseUtil.notNull(condition, "condition");
        final CreateMultipartUploadRequest request = CreateMultipartUploadRequest.builder()
                .bucket(bucket)
                .key(key)
                .build();
        return mapFailure(op, key, delegate.command(op, client -> client.createMultipartUpload(request)))
                .map(response -> {
                    final MultipartUpload upload = MultipartUpload.of(response.uploadId(), key);
                    multipartConditions.put(upload.getUploadId(), condition);
                    return upload;
                });
    }

    @Override
    public Mono<MultipartPart> uploadPart(
            final String op,
            final MultipartUpload upload,
            final int partNumber,
            final Flux<ByteBuffer> content)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(upload, "upload");
        AppbaseUtil.notNull(content, "content");
        if (partNumber < 1 || partNumber > MAX_MULTIPART_PARTS) {
            throw new IllegalArgumentException("partNumber is outside the supported range");
        }
        return Mono.defer(() -> {
            requireKnownUpload(op, upload);
            final UploadPartRequest request = UploadPartRequest.builder()
                    .bucket(bucket)
                    .key(upload.getKey())
                    .uploadId(upload.getUploadId())
                    .partNumber(partNumber)
                    .build();
            return Mono.usingWhen(
                    Mono.just(upload),
                    ignored -> mapFailure(op, upload.getKey(), delegate.command(
                                    op, client -> client.uploadPart(request, AsyncRequestBody.fromPublisher(content))))
                            .map(response -> new MultipartPart(partNumber, response.eTag())),
                    ignored -> Mono.empty(),
                    (ignored, failure) -> abortIgnoringFailure(op, upload),
                    ignored -> abortIgnoringFailure(op, upload));
        });
    }

    @Override
    public Mono<Void> completeMultipartUpload(
            final String op, final MultipartUpload upload, final List<MultipartPart> parts)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(upload, "upload");
        final List<MultipartPart> immutableParts = List.copyOf(AppbaseUtil.notNull(parts, "parts"));
        validateParts(op, immutableParts);
        return Mono.defer(() -> {
            final PutCondition condition = requireKnownUpload(op, upload);
            final List<CompletedPart> completedParts = immutableParts.stream()
                    .map(part -> CompletedPart.builder()
                            .partNumber(part.getPartNumber())
                            .eTag(part.getEtag())
                            .build())
                    .collect(Collectors.toList());
            final CompleteMultipartUploadRequest.Builder request = CompleteMultipartUploadRequest.builder()
                    .bucket(bucket)
                    .key(upload.getKey())
                    .uploadId(upload.getUploadId())
                    .multipartUpload(CompletedMultipartUpload.builder().parts(completedParts).build());
            applyCondition(request, condition);
            return mapFailure(op, upload.getKey(), delegate.command(
                    op, client -> client.completeMultipartUpload(request.build())))
                    .doOnSuccess(ignored -> multipartConditions.remove(upload.getUploadId(), condition))
                    .then();
        });
    }

    @Override
    public Mono<Void> abortMultipartUpload(final String op, final MultipartUpload upload) {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(upload, "upload");
        if (multipartConditions.remove(upload.getUploadId()) == null) {
            return Mono.empty();
        }
        final AbortMultipartUploadRequest request = AbortMultipartUploadRequest.builder()
                .bucket(bucket)
                .key(upload.getKey())
                .uploadId(upload.getUploadId())
                .build();
        return mapFailure(
                op,
                upload.getKey(),
                delegate.command(op, client -> client.abortMultipartUpload(request))
                        .onErrorResume(this::isNotFound, Mono.empty()))
                .then();
    }

    private ListPage toPage(final ListObjectsV2Response response) {
        final List<Blob> blobs = response.contents().stream()
                .map(item -> new Blob(
                        item.key(), item.size(), item.eTag(), Optional.empty(), item.lastModified()))
                .collect(Collectors.toList());
        return new ListPage(
                blobs,
                Optional.ofNullable(response.nextContinuationToken()).map(ListCursor::of));
    }

    private PutCondition requireKnownUpload(final String op, final MultipartUpload upload) {
        final PutCondition condition = multipartConditions.get(upload.getUploadId());
        if (condition == null) {
            throw ObjectStoreException.multipartRejected(op);
        }
        return condition;
    }

    private Mono<Void> abortIgnoringFailure(final String op, final MultipartUpload upload) {
        return abortMultipartUpload(op, upload).onErrorResume(ignored -> Mono.empty());
    }

    private <T> Mono<T> mapFailure(final String op, final String key, final Mono<T> operation) {
        return operation.onErrorMap(failure -> {
            final Throwable providerFailure = providerFailure(failure);
            if (providerFailure instanceof S3Exception) {
                final int status = ((S3Exception) providerFailure).statusCode();
                if (status == 404) {
                    return ObjectStoreException.notFound(op, key);
                }
                if (status == 412) {
                    return ObjectStoreException.preconditionFailed(op, key);
                }
            }
            return ObjectStoreException.operationFailed(op, key, providerFailure);
        });
    }

    private boolean isNotFound(final Throwable failure) {
        final Throwable providerFailure = providerFailure(failure);
        return providerFailure instanceof S3Exception && ((S3Exception) providerFailure).statusCode() == 404;
    }

    private static Throwable providerFailure(final Throwable failure) {
        return failure instanceof S3AccessorException && failure.getCause() != null ? failure.getCause() : failure;
    }

    private static void validate(final String op, final String key) {
        SafeIdentifiers.require(op, "op");
        if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH ||
                key.chars().anyMatch(Character::isISOControl))
        {
            throw new IllegalArgumentException("key must be non-blank, bounded, and contain no controls");
        }
    }

    private static void validateParts(final String op, final List<MultipartPart> parts) {
        if (parts.isEmpty()) {
            throw ObjectStoreException.multipartRejected(op);
        }
        int previous = 0;
        for (final MultipartPart part : parts) {
            if (part == null || part.getPartNumber() <= previous) {
                throw ObjectStoreException.multipartRejected(op);
            }
            previous = part.getPartNumber();
        }
    }

    private static void applyCondition(
            final PutObjectRequest.Builder request, final PutCondition condition)
    {
        if (condition.isIfAbsent()) {
            request.overrideConfiguration(configuration -> configuration.putHeader("If-None-Match", "*"));
        } else {
            condition.getExpectedEtag().ifPresent(etag ->
                    request.overrideConfiguration(configuration -> configuration.putHeader("If-Match", etag)));
        }
    }

    private static void applyCondition(
            final CompleteMultipartUploadRequest.Builder request, final PutCondition condition)
    {
        if (condition.isIfAbsent()) {
            request.overrideConfiguration(configuration -> configuration.putHeader("If-None-Match", "*"));
        } else {
            condition.getExpectedEtag().ifPresent(etag ->
                    request.overrideConfiguration(configuration -> configuration.putHeader("If-Match", etag)));
        }
    }
}
