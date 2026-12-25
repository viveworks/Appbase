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
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartPart;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartUpload;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectKeys;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreException;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import com.viveworks.appbase.core.util.AppbaseUtil;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.publisher.Sinks;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ListPartsResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * AWS S3 compatibility adapter for the provider-neutral object-store SPI. It deliberately reuses
 * the existing pooled {@link ReactiveS3Accessor}: client acquisition, timeout/retry, metrics,
 * tracing, exception-store reporting, and integration-service cleanup stay on the established S3
 * path instead of being duplicated in a second AWS leaf.
 *
 * <p>This adapter covers streaming and conditional put, full/ranged get, native continuation-token
 * pagination/list, idempotent delete, and native multipart upload with bounded verified cleanup.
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
    private final S3MultipartConfiguration multipartConfiguration;
    private final Map<String, MultipartSession> multipartSessions = new ConcurrentHashMap<>();
    private final AtomicInteger activePartUploads = new AtomicInteger();

    /**
     * Create an adapter scoped to one S3 bucket.
     *
     * @param delegate existing pooled reactive S3 accessor
     * @param bucket non-blank S3 bucket name
     */
    public S3ObjectStoreAccessor(final ReactiveS3Accessor delegate, final String bucket) {
        this(delegate, bucket, new S3MultipartConfiguration());
    }

    /**
     * Create an adapter scoped to one S3 bucket with explicit multipart policy.
     *
     * @param delegate existing pooled reactive S3 accessor
     * @param bucket non-blank S3 bucket name
     * @param multipartConfiguration bounded multipart policy
     */
    public S3ObjectStoreAccessor(
            final ReactiveS3Accessor delegate,
            final String bucket,
            final S3MultipartConfiguration multipartConfiguration)
    {
        this.delegate = AppbaseUtil.notNull(delegate, "delegate");
        this.bucket = AppbaseUtil.notBlank(bucket, "bucket").toString();
        this.multipartConfiguration = AppbaseUtil.notNull(
                multipartConfiguration, "multipartConfiguration");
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
        final Mono<String> write = condition.isIfAbsent() ?
                delegate.writeObjectIfAbsent(op, bucket, key, content) :
                delegate.writeObjectIfMatch(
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

    @Override
    public Mono<MultipartUpload> beginMultipartUpload(
            final String op, final String key, final PutCondition condition)
    {
        validateCall(op, key);
        AppbaseUtil.notNull(condition, "condition");
        return delegate.createMultipartUpload(op, bucket, key)
                .map(uploadId -> {
                    final MultipartUpload upload = MultipartUpload.of(uploadId, key);
                    multipartSessions.put(uploadId, new MultipartSession(upload, condition));
                    return upload;
                })
                .onErrorMap(failure -> mapMultipartFailure(op, key, failure));
    }

    @Override
    public Mono<MultipartPart> uploadPart(
            final String op,
            final MultipartUpload upload,
            final int partNumber,
            final Flux<ByteBuffer> content)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(content, "content");
        if (partNumber < 1 || partNumber > MAX_MULTIPART_PARTS) {
            throw new IllegalArgumentException(
                    "partNumber must be between 1 and " + MAX_MULTIPART_PARTS + " inclusive");
        }
        return Mono.defer(() -> {
            final MultipartSession session = requireSession(op, upload);
            acquirePartSlot(op);
            try {
                session.beginPart(op, partNumber);
            } catch (final ObjectStoreException failure) {
                activePartUploads.decrementAndGet();
                throw failure;
            }
            final AtomicLong contentBytes = new AtomicLong();
            final AtomicBoolean finalized = new AtomicBoolean();
            final Flux<ByteBuffer> boundedContent = content
                    .takeUntilOther(session.abortSignal())
                    .doOnNext(buffer -> {
                        final long size = contentBytes.addAndGet(buffer.remaining());
                        if (size > MAX_MULTIPART_PART_BYTES) {
                            throw ObjectStoreException.multipartLimitExceeded(op);
                        }
                    });
            return delegate.uploadMultipartPart(
                            op,
                            bucket,
                            upload.getKey(),
                            upload.getUploadId(),
                            partNumber,
                            boundedContent)
                    .flatMap(token -> session.storePart(op, partNumber, token, contentBytes.get()))
                    .onErrorResume(failure -> {
                        finishPart(session, finalized, SignalType.ON_ERROR);
                        return cleanupAfterFailure(op, session, failure);
                    })
                    .doFinally(signal -> finishPart(session, finalized, signal));
        });
    }

    @Override
    public Mono<Void> completeMultipartUpload(
            final String op, final MultipartUpload upload, final List<MultipartPart> parts)
    {
        SafeIdentifiers.require(op, "op");
        final List<MultipartPart> immutableParts = List.copyOf(AppbaseUtil.notNull(parts, "parts"));
        return Mono.defer(() -> {
            final MultipartSession session = requireSession(op, upload);
            final List<CompletedPart> nativeParts = session.beginCompletion(
                    op, immutableParts, multipartConfiguration.getMinimumNonFinalPartBytes());
            final Mono<Void> completion = completeNative(op, session, nativeParts);
            return completion
                    .doOnSuccess(ignored -> {
                        session.complete();
                        multipartSessions.remove(upload.getUploadId(), session);
                    })
                    .onErrorResume(failure -> cleanupAfterFailure(op, session, failure))
                    .doOnCancel(() -> triggerCancellationCleanup(op, session));
        });
    }

    @Override
    public Mono<Void> abortMultipartUpload(final String op, final MultipartUpload upload) {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(upload, "upload");
        final MultipartSession session = multipartSessions.get(upload.getUploadId());
        if (session == null) {
            return Mono.empty();
        }
        if (!session.upload.equals(upload)) {
            return Mono.error(ObjectStoreException.multipartRejected(op));
        }
        return cleanup(op, session);
    }

    /** The pooled delegate owns each borrowed client's lifecycle; this adapter holds none. */
    @Override
    public void close() {
        final Duration timeout = multipartConfiguration.getCleanupTimeout();
        Flux.fromIterable(List.copyOf(multipartSessions.values()))
                .flatMap(session -> cleanup("close-multipart", session))
                .then()
                .block(timeout);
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

    private Mono<Void> completeNative(
            final String op, final MultipartSession session, final List<CompletedPart> parts)
    {
        final MultipartUpload upload = session.upload;
        if (session.condition.isIfAbsent()) {
            return delegate.completeMultipartUploadIfAbsent(
                    op, bucket, upload.getKey(), upload.getUploadId(), parts);
        }
        if (session.condition.getExpectedEtag().isPresent()) {
            return delegate.completeMultipartUploadIfMatch(
                    op,
                    bucket,
                    upload.getKey(),
                    upload.getUploadId(),
                    parts,
                    session.condition.getExpectedEtag().orElseThrow());
        }
        return delegate.completeMultipartUpload(
                op, bucket, upload.getKey(), upload.getUploadId(), parts);
    }

    private MultipartSession requireSession(final String op, final MultipartUpload upload) {
        AppbaseUtil.notNull(upload, "upload");
        final MultipartSession session = multipartSessions.get(upload.getUploadId());
        if (session == null || !session.upload.equals(upload)) {
            throw ObjectStoreException.multipartRejected(op);
        }
        return session;
    }

    private void acquirePartSlot(final String op) {
        if (activePartUploads.incrementAndGet() > MAX_CONCURRENT_MULTIPART_PART_UPLOADS) {
            activePartUploads.decrementAndGet();
            throw ObjectStoreException.multipartLimitExceeded(op);
        }
    }

    private void finishPart(
            final MultipartSession session, final AtomicBoolean finalized, final SignalType signal)
    {
        if (finalized.compareAndSet(false, true)) {
            session.finishPart();
            activePartUploads.decrementAndGet();
        }
        if (signal == SignalType.CANCEL) {
            triggerCancellationCleanup("cancel-multipart", session);
        }
    }

    private <T> Mono<T> cleanupAfterFailure(
            final String op, final MultipartSession session, final Throwable failure)
    {
        final Throwable mapped = mapMultipartFailure(op, session.upload.getKey(), failure);
        return cleanup(op, session)
                .onErrorResume(cleanupFailure -> Mono.empty())
                .then(Mono.error(mapped));
    }

    private void triggerCancellationCleanup(final String op, final MultipartSession session) {
        cleanup(op, session).subscribe(ignored -> { }, ignored -> { });
    }

    private Mono<Void> cleanup(final String op, final MultipartSession session) {
        final Mono<Void> existing = session.cleanup.get();
        if (existing != null) {
            return existing;
        }
        session.startAbort();
        final Mono<Void> created = cleanupAttempt(op, session, 1)
                .then(session.drained())
                .timeout(multipartConfiguration.getCleanupTimeout())
                .onErrorMap(failure -> ObjectStoreException.multipartCleanupFailed(op, failure))
                .doOnSuccess(ignored -> {
                    session.finishAbort();
                    multipartSessions.remove(session.upload.getUploadId(), session);
                })
                .doOnError(ignored -> session.cleanup.set(null))
                .cache();
        return session.cleanup.compareAndSet(null, created) ? created : session.cleanup.get();
    }

    private Mono<Void> cleanupAttempt(
            final String op, final MultipartSession session, final int attempt)
    {
        final MultipartUpload upload = session.upload;
        return delegate.abortMultipartUpload(
                        op, bucket, upload.getKey(), upload.getUploadId())
                .onErrorResume(this::isNoSuchUpload, ignored -> Mono.empty())
                .then(delegate.listMultipartParts(
                                op, bucket, upload.getKey(), upload.getUploadId())
                        .map(S3ObjectStoreAccessor::uploadIsAbsent)
                        .onErrorResume(this::isNoSuchUpload, ignored -> Mono.just(true)))
                .flatMap(absent -> {
                    if (absent) {
                        return Mono.empty();
                    }
                    if (attempt >= multipartConfiguration.getCleanupMaxAttempts()) {
                        return Mono.error(new IllegalStateException("multipart cleanup attempt limit reached"));
                    }
                    return Mono.delay(multipartConfiguration.getCleanupBackoff())
                            .then(cleanupAttempt(op, session, attempt + 1));
                });
    }

    private static boolean uploadIsAbsent(final ListPartsResponse response) {
        return response.parts().isEmpty() && !Boolean.TRUE.equals(response.isTruncated());
    }

    private boolean isNoSuchUpload(final Throwable failure) {
        final S3Exception s3Failure = findS3Failure(failure);
        return s3Failure != null && s3Failure.statusCode() == HTTP_NOT_FOUND;
    }

    private static Throwable mapMultipartFailure(
            final String op, final String key, final Throwable failure)
    {
        if (failure instanceof ObjectStoreException) {
            return failure;
        }
        final S3Exception s3Failure = findS3Failure(failure);
        if (s3Failure != null) {
            final String errorCode = s3Failure.awsErrorDetails() == null ?
                    null : s3Failure.awsErrorDetails().errorCode();
            if ("EntityTooSmall".equals(errorCode) ||
                    "InvalidPart".equals(errorCode) ||
                    "InvalidPartOrder".equals(errorCode) ||
                    "NoSuchUpload".equals(errorCode) ||
                    s3Failure.statusCode() == HTTP_NOT_FOUND)
            {
                return ObjectStoreException.multipartRejected(op);
            }
            if (isPreconditionRejection(s3Failure.statusCode())) {
                return ObjectStoreException.preconditionFailed(op, key);
            }
        }
        return mapFailure(op, key, failure);
    }

    private static final class MultipartSession {

        private enum State {
            ACTIVE,
            COMPLETING,
            ABORTING,
            TERMINAL
        }

        private final MultipartUpload upload;
        private final PutCondition condition;
        private final Map<Integer, PartRecord> parts = new ConcurrentHashMap<>();
        private final AtomicReference<Mono<Void>> cleanup = new AtomicReference<>();
        private final Sinks.One<Void> abortSignal = Sinks.one();
        private final Sinks.One<Void> drained = Sinks.one();
        private State state = State.ACTIVE;
        private int inFlight;

        MultipartSession(final MultipartUpload upload, final PutCondition condition) {
            this.upload = upload;
            this.condition = condition;
        }

        synchronized void beginPart(final String op, final int partNumber) {
            requireActive(op);
            if (partNumber < 1 || partNumber > MAX_MULTIPART_PARTS) {
                throw ObjectStoreException.multipartRejected(op);
            }
            inFlight++;
        }

        synchronized Mono<MultipartPart> storePart(
                final String op, final int partNumber, final String token, final long bytes)
        {
            requireActive(op);
            final MultipartPart receipt = new MultipartPart(partNumber, token);
            parts.put(partNumber, new PartRecord(receipt, bytes));
            return Mono.just(receipt);
        }

        synchronized void finishPart() {
            if (inFlight > 0) {
                inFlight--;
            }
            if (state == State.ABORTING && inFlight == 0) {
                drained.tryEmitEmpty();
            }
        }

        synchronized List<CompletedPart> beginCompletion(
                final String op,
                final List<MultipartPart> receipts,
                final int minimumNonFinalPartBytes)
        {
            requireActive(op);
            if (inFlight != 0 || receipts.isEmpty()) {
                throw ObjectStoreException.multipartRejected(op);
            }
            final List<CompletedPart> completed = new ArrayList<>();
            int previous = 0;
            long totalBytes = 0L;
            for (int index = 0; index < receipts.size(); index++) {
                final MultipartPart receipt = receipts.get(index);
                if (receipt == null || receipt.getPartNumber() <= previous) {
                    throw ObjectStoreException.multipartRejected(op);
                }
                final PartRecord stored = parts.get(receipt.getPartNumber());
                if (stored == null || !stored.receipt.equals(receipt)) {
                    throw ObjectStoreException.multipartRejected(op);
                }
                if (index < receipts.size() - 1 && stored.bytes < minimumNonFinalPartBytes) {
                    throw ObjectStoreException.multipartRejected(op);
                }
                totalBytes += stored.bytes;
                if (totalBytes > MAX_MULTIPART_OBJECT_BYTES) {
                    throw ObjectStoreException.multipartLimitExceeded(op);
                }
                completed.add(CompletedPart.builder()
                        .partNumber(receipt.getPartNumber())
                        .eTag(receipt.getCompletionToken())
                        .build());
                previous = receipt.getPartNumber();
            }
            state = State.COMPLETING;
            return completed;
        }

        synchronized void startAbort() {
            if (state != State.TERMINAL) {
                state = State.ABORTING;
                abortSignal.tryEmitEmpty();
                if (inFlight == 0) {
                    drained.tryEmitEmpty();
                }
            }
        }

        Mono<Void> abortSignal() {
            return abortSignal.asMono();
        }

        Mono<Void> drained() {
            synchronized (this) {
                if (inFlight == 0) {
                    return Mono.empty();
                }
            }
            return drained.asMono();
        }

        synchronized void complete() {
            state = State.TERMINAL;
            parts.clear();
        }

        synchronized void finishAbort() {
            state = State.TERMINAL;
            parts.clear();
        }

        private void requireActive(final String op) {
            if (state != State.ACTIVE) {
                throw ObjectStoreException.multipartRejected(op);
            }
        }
    }

    private static final class PartRecord {

        private final MultipartPart receipt;
        private final long bytes;

        PartRecord(final MultipartPart receipt, final long bytes) {
            this.receipt = receipt;
            this.bytes = bytes;
        }
    }
}
