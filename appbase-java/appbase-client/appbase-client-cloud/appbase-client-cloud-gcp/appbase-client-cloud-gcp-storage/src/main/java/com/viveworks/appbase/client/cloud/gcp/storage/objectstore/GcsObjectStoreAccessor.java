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

package com.viveworks.appbase.client.cloud.gcp.storage.objectstore;

import com.google.api.gax.paging.Page;
import com.google.cloud.ReadChannel;
import com.google.cloud.WriteChannel;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.google.cloud.storage.StorageOptions;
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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Google Cloud Storage implementation of the provider-neutral object-store contract. Blocking
 * SDK calls and channel writes run on a configured scheduler; the default uses Reactor's bounded
 * elastic scheduler. Credentials are never retained here: {@link #fromDefaultCredentials} uses
 * Google Application Default Credentials, while tests and custom deployments inject a configured
 * {@link Storage} client.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class GcsObjectStoreAccessor implements ObjectStoreAccessor {

    private static final int HTTP_NOT_FOUND = 404;
    private static final int HTTP_CONFLICT = 409;
    private static final int HTTP_PRECONDITION_FAILED = 412;
    private static final int MAX_ACTIVE_MULTIPART_UPLOADS = 16;

    private final Storage storage;
    private final String bucket;
    private final Scheduler blockingScheduler;
    private final Map<String, MultipartSession> multipartSessions = new ConcurrentHashMap<>();
    private final AtomicInteger activePartUploads = new AtomicInteger();

    /**
     * Creates an accessor with an injected, deployment-configured SDK client.
     *
     * @param storage configured Google Cloud Storage client
     * @param bucket existing object-store bucket
     */
    public GcsObjectStoreAccessor(final Storage storage, final String bucket) {
        this(storage, bucket, Schedulers.boundedElastic());
    }

    GcsObjectStoreAccessor(
            final Storage storage, final String bucket, final Scheduler blockingScheduler)
    {
        this.storage = java.util.Objects.requireNonNull(storage, "storage");
        this.bucket = requireNonBlank(bucket, "bucket");
        this.blockingScheduler = java.util.Objects.requireNonNull(
                blockingScheduler, "blockingScheduler");
    }

    /**
     * Creates a leaf backed by Google Application Default Credentials.
     *
     * @param configuration non-secret project and bucket selection
     * @return a configured GCS accessor
     */
    public static GcsObjectStoreAccessor fromDefaultCredentials(
            final GcsObjectStoreConfiguration configuration)
    {
        final GcsObjectStoreConfiguration checked = java.util.Objects.requireNonNull(
                configuration, "configuration");
        final Storage storage = StorageOptions.newBuilder()
                .setProjectId(checked.getProjectId())
                .build()
                .getService();
        return new GcsObjectStoreAccessor(storage, checked.getBucket());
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
        final Mono<WriteChannel> channel = Mono.fromCallable(() -> openWriter(op, key, condition))
                .subscribeOn(blockingScheduler);
        return Mono.usingWhen(
                        channel,
                        writer -> content.publishOn(blockingScheduler)
                                .doOnNext(buffer -> writeFully(writer, buffer.asReadOnlyBuffer()))
                                .then(),
                        this::closeChannel,
                        (writer, failure) -> closeChannel(writer),
                        this::closeChannel)
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    @Override
    public Mono<InputStream> get(final String op, final String key) {
        return openReader(op, key, Optional.empty());
    }

    @Override
    public Mono<InputStream> get(final String op, final String key, final ByteRange range) {
        return openReader(op, key, Optional.of(java.util.Objects.requireNonNull(range, "range")));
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
        return Mono.fromCallable(() -> listNative(checkedPrefix, cursor, pageSize))
                .subscribeOn(blockingScheduler)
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
        return Mono.fromRunnable(() -> storage.delete(BlobId.of(bucket, key)))
                .subscribeOn(blockingScheduler)
                .onErrorMap(failure -> mapFailure(op, key, failure))
                .then();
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
                    .flatMap(ordered -> {
                        final Flux<ByteBuffer> content = Flux.fromIterable(ordered)
                                .map(bytes -> ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                        return put(op, upload.getKey(), content, session.condition);
                    })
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

    private static String requireNonBlank(final String value, final String name) {
        final String checked = java.util.Objects.requireNonNull(value, name);
        if (checked.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return checked;
    }

    private static void validateCall(final String op, final String key) {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
    }

    private WriteChannel openWriter(
            final String op, final String key, final PutCondition condition)
    {
        final BlobId blobId = BlobId.of(bucket, key);
        final BlobInfo blobInfo = BlobInfo.newBuilder(blobId).build();
        if (condition.isIfAbsent()) {
            return storage.writer(blobInfo, Storage.BlobWriteOption.doesNotExist());
        }
        if (condition.getExpectedEtag().isPresent()) {
            final com.google.cloud.storage.Blob current = storage.get(blobId);
            if (current == null || !condition.getExpectedEtag().orElseThrow().equals(current.getEtag())) {
                throw ObjectStoreException.preconditionFailed(op, key);
            }
            return storage.writer(
                    blobInfo, Storage.BlobWriteOption.generationMatch(current.getGeneration()));
        }
        return storage.writer(blobInfo);
    }

    private Mono<InputStream> openReader(
            final String op, final String key, final Optional<ByteRange> range)
    {
        validateCall(op, key);
        return Mono.fromCallable(() -> {
            final com.google.cloud.storage.Blob blob = storage.get(BlobId.of(bucket, key));
            if (blob == null) {
                throw ObjectStoreException.notFound(op, key);
            }
            final ReadChannel reader = storage.reader(blob.getBlobId());
            if (range.isEmpty()) {
                return (InputStream) new ChannelInputStream(reader);
            }
            final ByteRange requested = range.orElseThrow();
            if (requested.getStart() >= blob.getSize()) {
                reader.close();
                throw ObjectStoreException.rangeOutOfBounds(
                        op, key, blob.getSize(), requested.getStart());
            }
            reader.seek(requested.getStart());
            final long lastByte = requested.getEnd().isPresent() ?
                    Math.min(requested.getEnd().getAsLong(), blob.getSize() - 1) :
                    blob.getSize() - 1;
            return (InputStream) new LimitedInputStream(
                    new ChannelInputStream(reader), lastByte - requested.getStart() + 1);
        }).subscribeOn(blockingScheduler)
                .onErrorMap(failure -> mapFailure(op, key, failure));
    }

    private ListPage listNative(
            final String prefix, final Optional<ListCursor> cursor, final int pageSize)
    {
        final List<Storage.BlobListOption> options = new ArrayList<>();
        options.add(Storage.BlobListOption.prefix(prefix));
        options.add(Storage.BlobListOption.pageSize(pageSize));
        cursor.ifPresent(value -> options.add(Storage.BlobListOption.pageToken(value.getToken())));
        final Page<com.google.cloud.storage.Blob> page = storage.list(
                bucket, options.toArray(new Storage.BlobListOption[0]));
        final List<Blob> blobs = new ArrayList<>();
        page.getValues().forEach(value -> blobs.add(toNeutralBlob(value)));
        return new ListPage(
                blobs,
                Optional.ofNullable(page.getNextPageToken()).map(ListCursor::of));
    }

    private static Blob toNeutralBlob(final com.google.cloud.storage.Blob value) {
        final Instant updated = value.getUpdateTimeOffsetDateTime().toInstant();
        return new Blob(
                value.getName(),
                value.getSize(),
                value.getEtag(),
                Optional.ofNullable(value.getGeneration()).map(String::valueOf),
                updated);
    }

    private Mono<byte[]> collectPart(final String op, final Flux<ByteBuffer> content) {
        return content.limitRate(1)
                .publishOn(blockingScheduler, 1)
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

    private void finishPart(
            final MultipartSession session, final AtomicBoolean finalized)
    {
        if (finalized.compareAndSet(false, true)) {
            session.finishPart();
            activePartUploads.decrementAndGet();
        }
    }

    private static void writeFully(final WriteChannel channel, final ByteBuffer buffer) {
        try {
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private Mono<Void> closeChannel(final WriteChannel channel) {
        return Mono.fromRunnable(() -> {
            try {
                channel.close();
            } catch (final IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }).subscribeOn(blockingScheduler).then();
    }

    private static Throwable mapFailure(
            final String op, final String key, final Throwable failure)
    {
        if (failure instanceof ObjectStoreException) {
            return failure;
        }
        final StorageException storageFailure = findStorageFailure(failure);
        if (storageFailure != null && storageFailure.getCode() == HTTP_NOT_FOUND) {
            return ObjectStoreException.notFound(op, key);
        }
        if (storageFailure != null &&
                (storageFailure.getCode() == HTTP_CONFLICT ||
                        storageFailure.getCode() == HTTP_PRECONDITION_FAILED))
        {
            return ObjectStoreException.preconditionFailed(op, key);
        }
        return ObjectStoreException.operationFailed(op, key, failure);
    }

    private static StorageException findStorageFailure(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof StorageException) {
                return (StorageException) current;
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
            final Mono<Void> drain;
            if (inFlight == 0) {
                drain = Mono.empty();
            } else {
                drain = drained.asMono();
            }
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

    private static final class ChannelInputStream extends InputStream {

        private final ReadChannel channel;

        private ChannelInputStream(final ReadChannel channel) {
            this.channel = channel;
        }

        @Override
        public int read() throws IOException {
            final ByteBuffer one = ByteBuffer.allocate(1);
            int read;
            do {
                read = channel.read(one);
            } while (read == 0);
            return read < 0 ? -1 : Byte.toUnsignedInt(one.array()[0]);
        }

        @Override
        public int read(final byte[] bytes, final int offset, final int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            int read;
            do {
                read = channel.read(ByteBuffer.wrap(bytes, offset, length));
            } while (read == 0);
            return read;
        }

        @Override
        public void close() throws IOException {
            channel.close();
        }
    }

    private static final class LimitedInputStream extends FilterInputStream {

        private long remaining;

        private LimitedInputStream(final InputStream input, final long remaining) {
            super(input);
            this.remaining = remaining;
        }

        @Override
        public int read() throws IOException {
            if (remaining == 0) {
                return -1;
            }
            final int value = super.read();
            if (value >= 0) {
                remaining--;
            }
            return value;
        }

        @Override
        public int read(final byte[] bytes, final int offset, final int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            if (remaining == 0) {
                return -1;
            }
            final int read = super.read(bytes, offset, (int) Math.min(length, remaining));
            if (read > 0) {
                remaining -= read;
            }
            return read;
        }
    }
}
