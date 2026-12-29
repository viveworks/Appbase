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

package com.viveworks.appbase.client.cloud.azure.storage.objectstore;

import com.azure.core.http.rest.PagedResponse;
import com.azure.storage.blob.BlobAsyncClient;
import com.azure.storage.blob.BlobContainerAsyncClient;
import com.azure.storage.blob.models.BlobItem;
import com.azure.storage.blob.models.BlobItemProperties;
import com.azure.storage.blob.models.BlobRange;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.models.ListBlobsOptions;
import com.azure.storage.blob.models.ParallelTransferOptions;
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
import org.reactivestreams.Subscription;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.publisher.Sinks;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Azure Blob implementation of the provider-neutral object-store contract. The leaf accepts a
 * configured async container client and never accepts raw credentials. Ordinary puts use the
 * SDK's streaming upload; multipart parts remain bounded and process-local until one conditional
 * atomic upload publishes the completed object.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AzureBlobObjectStoreAccessor implements ObjectStoreAccessor {

    private static final int HTTP_UNAUTHORIZED = 401;
    private static final int HTTP_FORBIDDEN = 403;
    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;
    private static final int HTTP_PRECONDITION_FAILED = 412;
    private static final int MAX_ACTIVE_MULTIPART_UPLOADS = 16;

    private final BlobContainerAsyncClient container;
    private final Map<String, MultipartSession> multipartSessions = new ConcurrentHashMap<>();
    private final AtomicInteger activePartUploads = new AtomicInteger();

    /**
     * Creates an accessor with an injected, deployment-configured Azure SDK client.
     *
     * @param container configured asynchronous Blob container client
     */
    public AzureBlobObjectStoreAccessor(final BlobContainerAsyncClient container) {
        this.container = java.util.Objects.requireNonNull(container, "container");
    }

    @Override
    public Mono<Void> put(final String op, final String key, final Flux<ByteBuffer> content) {
        return put(op, key, content, PutCondition.always());
    }

    @Override
    public Mono<Void> put(
            final String op,
            final String key,
            final Flux<ByteBuffer> content,
            final PutCondition condition)
    {
        validateCall(op, key);
        java.util.Objects.requireNonNull(content, "content");
        java.util.Objects.requireNonNull(condition, "condition");
        final BlobAsyncClient blob = container.getBlobAsyncClient(key);
        final ParallelTransferOptions transfer = new ParallelTransferOptions()
                .setBlockSizeLong((long) MAX_MULTIPART_PART_BYTES)
                .setMaxConcurrency(1);
        return blob.uploadWithResponse(
                        content.map(ByteBuffer::asReadOnlyBuffer),
                        transfer,
                        null,
                        null,
                        null,
                        requestConditions(condition))
                .then()
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<InputStream> get(final String op, final String key) {
        validateCall(op, key);
        final BlobAsyncClient blob = container.getBlobAsyncClient(key);
        return blob.getProperties()
                .map(ignored -> (InputStream) new ReactiveInputStream(blob.downloadStream()))
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<InputStream> get(final String op, final String key, final ByteRange range) {
        validateCall(op, key);
        final ByteRange checkedRange = java.util.Objects.requireNonNull(range, "range");
        final BlobAsyncClient blob = container.getBlobAsyncClient(key);
        return blob.getProperties()
                .flatMap(properties -> openRange(op, key, blob, properties.getBlobSize(), checkedRange))
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<ListPage> listPage(
            final String op,
            final String prefix,
            final Optional<ListCursor> cursor,
            final int pageSize)
    {
        SafeIdentifiers.require(op, "op");
        final String checkedPrefix = ObjectKeys.requireValid(prefix);
        java.util.Objects.requireNonNull(cursor, "cursor");
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("pageSize is outside the supported range");
        }
        final ListBlobsOptions options = new ListBlobsOptions()
                .setPrefix(checkedPrefix)
                .setMaxResultsPerPage(pageSize);
        final String token = cursor.map(ListCursor::getToken).orElse(null);
        return container.listBlobs(options, token)
                .byPage()
                .next()
                .map(AzureBlobObjectStoreAccessor::toNeutralPage)
                .onErrorMap(failure -> mapFailure(op, checkedPrefix, failure));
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
        return container.getBlobAsyncClient(key)
                .deleteIfExists()
                .then()
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<MultipartUpload> beginMultipartUpload(
            final String op, final String key, final PutCondition condition)
    {
        validateCall(op, key);
        java.util.Objects.requireNonNull(condition, "condition");
        return Mono.fromCallable(() -> {
            synchronized (multipartSessions) {
                if (multipartSessions.size() >= MAX_ACTIVE_MULTIPART_UPLOADS) {
                    throw ObjectStoreException.multipartLimitExceeded(op);
                }
                final MultipartUpload upload = MultipartUpload.of(UUID.randomUUID().toString(), key);
                multipartSessions.put(upload.getUploadId(), new MultipartSession(upload, condition));
                return upload;
            }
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
        java.util.Objects.requireNonNull(content, "content");
        if (partNumber < 1 || partNumber > MAX_MULTIPART_PARTS) {
            throw new IllegalArgumentException("partNumber is outside the supported range");
        }
        return Mono.defer(() -> {
            final MultipartSession session = requireSession(op, upload);
            if (activePartUploads.incrementAndGet() > MAX_CONCURRENT_MULTIPART_PART_UPLOADS) {
                activePartUploads.decrementAndGet();
                return Mono.error(ObjectStoreException.multipartLimitExceeded(op));
            }
            try {
                session.beginPart(op);
            } catch (final ObjectStoreException failure) {
                activePartUploads.decrementAndGet();
                throw failure;
            }
            final AtomicBoolean finalized = new AtomicBoolean();
            return collectPart(op, content.takeUntilOther(session.abortSignal()))
                    .map(bytes -> session.store(op, partNumber, bytes))
                    .onErrorResume(failure -> {
                        finishPart(session, finalized);
                        if (session.isAborting()) {
                            return Mono.error(failure);
                        }
                        return abortSession(upload, session).then(Mono.error(failure));
                    })
                    .doFinally(signal -> {
                        finishPart(session, finalized);
                        if (signal == SignalType.CANCEL) {
                            abortSession(upload, session).subscribe(
                                    ignored -> { }, ignored -> { });
                        }
                    });
        });
    }

    @Override
    public Mono<Void> completeMultipartUpload(
            final String op, final MultipartUpload upload, final List<MultipartPart> parts)
    {
        SafeIdentifiers.require(op, "op");
        return Mono.defer(() -> {
            final MultipartSession session = requireSession(op, upload);
            final AtomicBoolean completionStarted = new AtomicBoolean();
            return Mono.fromCallable(() -> session.complete(op, parts))
                    .doOnNext(ignored -> completionStarted.set(true))
                    .flatMap(ordered -> put(
                            op,
                            upload.getKey(),
                            Flux.fromIterable(ordered)
                                    .map(bytes -> ByteBuffer.wrap(bytes).asReadOnlyBuffer()),
                            session.condition))
                    .doFinally(ignored -> {
                        if (completionStarted.get()) {
                            session.finishCompletion();
                            multipartSessions.remove(upload.getUploadId(), session);
                        }
                    });
        });
    }

    @Override
    public Mono<Void> abortMultipartUpload(final String op, final MultipartUpload upload) {
        SafeIdentifiers.require(op, "op");
        java.util.Objects.requireNonNull(upload, "upload");
        final MultipartSession session = multipartSessions.get(upload.getUploadId());
        if (session == null) {
            return Mono.empty();
        }
        if (!session.upload.equals(upload)) {
            return Mono.error(ObjectStoreException.multipartRejected(op));
        }
        return abortSession(upload, session);
    }

    @Override
    public void close() {
        Flux.fromIterable(List.copyOf(multipartSessions.values()))
                .flatMap(session -> abortSession(session.upload, session))
                .then()
                .block();
    }

    private static void validateCall(final String op, final String key) {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
    }

    private static BlobRequestConditions requestConditions(final PutCondition condition) {
        final BlobRequestConditions request = new BlobRequestConditions();
        if (condition.isIfAbsent()) {
            request.setIfNoneMatch("*");
        }
        condition.getExpectedEtag().ifPresent(request::setIfMatch);
        return request;
    }

    private static Mono<InputStream> openRange(
            final String op,
            final String key,
            final BlobAsyncClient blob,
            final long objectLength,
            final ByteRange range)
    {
        if (range.getStart() >= objectLength) {
            return Mono.error(ObjectStoreException.rangeOutOfBounds(
                    op, key, objectLength, range.getStart()));
        }
        final long last = range.getEnd().isPresent() ?
                Math.min(range.getEnd().getAsLong(), objectLength - 1L) :
                objectLength - 1L;
        final BlobRange nativeRange = new BlobRange(range.getStart(), last - range.getStart() + 1L);
        return blob.downloadStreamWithResponse(nativeRange, null, null, false)
                .map(response -> (InputStream) new ReactiveInputStream(response.getValue()));
    }

    private static ListPage toNeutralPage(final PagedResponse<BlobItem> page) {
        final List<Blob> blobs = page.getValue().stream()
                .map(AzureBlobObjectStoreAccessor::toNeutralBlob)
                .toList();
        return new ListPage(
                blobs,
                Optional.ofNullable(page.getContinuationToken()).map(ListCursor::of));
    }

    private static Blob toNeutralBlob(final BlobItem value) {
        final BlobItemProperties properties = java.util.Objects.requireNonNull(
                value.getProperties(), "blob properties");
        final Instant updated = properties.getLastModified().toInstant();
        return new Blob(
                value.getName(),
                properties.getContentLength(),
                properties.getETag(),
                Optional.ofNullable(value.getVersionId()),
                updated);
    }

    private static Mono<byte[]> collectPart(final String op, final Flux<ByteBuffer> content) {
        return content.limitRate(1)
                .collect(ByteArrayOutputStream::new, (output, buffer) -> {
                    final ByteBuffer copy = buffer.asReadOnlyBuffer();
                    if ((long) output.size() + copy.remaining() > MAX_MULTIPART_PART_BYTES) {
                        throw ObjectStoreException.multipartLimitExceeded(op);
                    }
                    final byte[] bytes = new byte[copy.remaining()];
                    copy.get(bytes);
                    output.writeBytes(bytes);
                })
                .map(ByteArrayOutputStream::toByteArray);
    }

    private MultipartSession requireSession(final String op, final MultipartUpload upload) {
        java.util.Objects.requireNonNull(upload, "upload");
        final MultipartSession session = multipartSessions.get(upload.getUploadId());
        if (session == null || !session.upload.equals(upload)) {
            throw ObjectStoreException.multipartRejected(op);
        }
        return session;
    }

    private Mono<Void> abortSession(
            final MultipartUpload upload, final MultipartSession session)
    {
        return session.abort()
                .doOnSuccess(ignored -> multipartSessions.remove(upload.getUploadId(), session));
    }

    private void finishPart(final MultipartSession session, final AtomicBoolean finalized) {
        if (finalized.compareAndSet(false, true)) {
            session.finishPart();
            activePartUploads.decrementAndGet();
        }
    }

    private static Throwable mapFailure(
            final String op, final String key, final Throwable failure)
    {
        if (failure instanceof ObjectStoreException) {
            return failure;
        }
        final BlobStorageException storageFailure = findStorageFailure(failure);
        if (storageFailure != null && storageFailure.getStatusCode() == HTTP_NOT_FOUND) {
            return ObjectStoreException.notFound(op, key);
        }
        if (storageFailure != null &&
                (storageFailure.getStatusCode() == HTTP_CONFLICT ||
                        storageFailure.getStatusCode() == HTTP_PRECONDITION_FAILED))
        {
            return ObjectStoreException.preconditionFailed(op, key);
        }
        if (storageFailure != null &&
                (storageFailure.getStatusCode() == HTTP_UNAUTHORIZED ||
                        storageFailure.getStatusCode() == HTTP_FORBIDDEN))
        {
            return ObjectStoreException.operationFailed(op, key, storageFailure);
        }
        return ObjectStoreException.operationFailed(op, key, failure);
    }

    private static BlobStorageException findStorageFailure(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof BlobStorageException) {
                return (BlobStorageException) current;
            }
            current = current.getCause();
        }
        return null;
    }

    private static String receipt(final byte[] bytes) {
        try {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (final NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", failure);
        }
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
        private final Map<Integer, StoredPart> parts = new ConcurrentHashMap<>();
        private final Sinks.One<Void> abortSignal = Sinks.one();
        private final Sinks.One<Void> drained = Sinks.one();
        private Mono<Void> abortOperation;
        private State state = State.ACTIVE;
        private int inFlight;

        private MultipartSession(final MultipartUpload upload, final PutCondition condition) {
            this.upload = upload;
            this.condition = condition;
        }

        private synchronized void beginPart(final String op) {
            requireActive(op);
            inFlight++;
        }

        private synchronized MultipartPart store(
                final String op, final int partNumber, final byte[] bytes)
        {
            requireActive(op);
            final long retained = parts.values().stream()
                    .mapToLong(value -> value.bytes.length)
                    .sum();
            if (retained + bytes.length > MAX_MULTIPART_OBJECT_BYTES) {
                throw ObjectStoreException.multipartLimitExceeded(op);
            }
            final StoredPart stored = new StoredPart(bytes, receipt(bytes));
            if (parts.putIfAbsent(partNumber, stored) != null) {
                throw ObjectStoreException.multipartRejected(op);
            }
            return new MultipartPart(partNumber, stored.receipt);
        }

        private synchronized List<byte[]> complete(
                final String op, final List<MultipartPart> receipts)
        {
            java.util.Objects.requireNonNull(receipts, "parts");
            requireActive(op);
            if (inFlight != 0 || receipts.isEmpty()) {
                throw ObjectStoreException.multipartRejected(op);
            }
            final List<MultipartPart> ordered = receipts.stream()
                    .sorted(Comparator.comparingInt(MultipartPart::getPartNumber))
                    .toList();
            if (!ordered.equals(receipts)) {
                throw ObjectStoreException.multipartRejected(op);
            }
            final List<byte[]> result = new ArrayList<>();
            for (int index = 0; index < ordered.size(); index++) {
                final MultipartPart item = ordered.get(index);
                final StoredPart stored = parts.get(item.getPartNumber());
                if (stored == null || !stored.receipt.equals(item.getCompletionToken())) {
                    throw ObjectStoreException.multipartRejected(op);
                }
                if (index < ordered.size() - 1 &&
                        stored.bytes.length < MIN_MULTIPART_NON_FINAL_PART_BYTES)
                {
                    throw ObjectStoreException.multipartRejected(op);
                }
                result.add(stored.bytes);
            }
            if (result.size() != parts.size()) {
                throw ObjectStoreException.multipartRejected(op);
            }
            state = State.COMPLETING;
            return result;
        }

        private synchronized void finishPart() {
            if (inFlight > 0) {
                inFlight--;
            }
            if (state == State.ABORTING && inFlight == 0) {
                drained.tryEmitEmpty();
            }
        }

        private Mono<Void> abortSignal() {
            return abortSignal.asMono();
        }

        private synchronized boolean isAborting() {
            return state == State.ABORTING;
        }

        private synchronized Mono<Void> abort() {
            if (abortOperation != null) {
                return abortOperation;
            }
            state = State.ABORTING;
            abortSignal.tryEmitEmpty();
            final Mono<Void> drain = inFlight == 0 ? Mono.empty() : drained.asMono();
            abortOperation = drain.doOnSuccess(ignored -> finishAbort()).cache();
            return abortOperation;
        }

        private synchronized void finishCompletion() {
            state = State.TERMINAL;
            parts.clear();
        }

        private synchronized void finishAbort() {
            state = State.TERMINAL;
            parts.clear();
        }

        private void requireActive(final String op) {
            if (state != State.ACTIVE) {
                throw ObjectStoreException.multipartRejected(op);
            }
        }
    }

    private static final class StoredPart {

        private final byte[] bytes;
        private final String receipt;

        private StoredPart(final byte[] bytes, final String receipt) {
            this.bytes = bytes;
            this.receipt = receipt;
        }
    }

    private static final class ReactiveInputStream extends InputStream {

        private static final Object COMPLETE = new Object();

        private final BlockingQueue<Object> signals = new ArrayBlockingQueue<>(2);
        private final StreamSubscriber subscriber = new StreamSubscriber();
        private ByteBuffer current = ByteBuffer.allocate(0);
        private boolean closed;

        private ReactiveInputStream(final Flux<ByteBuffer> source) {
            source.subscribe(subscriber);
        }

        @Override
        public int read() throws IOException {
            final byte[] one = new byte[1];
            final int read = read(one, 0, 1);
            return read < 0 ? -1 : Byte.toUnsignedInt(one[0]);
        }

        @Override
        public int read(final byte[] bytes, final int offset, final int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, bytes.length);
            if (length == 0) {
                return 0;
            }
            requireOpen();
            while (!current.hasRemaining()) {
                final Object signal = takeSignal();
                if (signal == COMPLETE) {
                    return -1;
                }
                if (signal instanceof Throwable) {
                    throw new IOException("Azure Blob download failed", (Throwable) signal);
                }
                current = ((ByteBuffer) signal).asReadOnlyBuffer();
                subscriber.requestNext();
            }
            final int count = Math.min(length, current.remaining());
            current.get(bytes, offset, count);
            return count;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                subscriber.cancel();
                signals.clear();
                signals.offer(COMPLETE);
            }
        }

        private Object takeSignal() throws IOException {
            try {
                return signals.take();
            } catch (final InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while reading Azure Blob content", failure);
            }
        }

        private void requireOpen() throws IOException {
            if (closed) {
                throw new IOException("Stream is closed");
            }
        }

        private final class StreamSubscriber extends BaseSubscriber<ByteBuffer> {

            @Override
            protected void hookOnSubscribe(final Subscription subscription) {
                request(1);
            }

            @Override
            protected void hookOnNext(final ByteBuffer value) {
                offerSignal(value.asReadOnlyBuffer());
            }

            @Override
            protected void hookOnComplete() {
                offerSignal(COMPLETE);
            }

            @Override
            protected void hookOnError(final Throwable failure) {
                offerSignal(failure);
            }

            private void requestNext() {
                request(1);
            }

            private void offerSignal(final Object value) {
                if (!closed && !signals.offer(value)) {
                    cancel();
                }
            }
        }
    }
}
