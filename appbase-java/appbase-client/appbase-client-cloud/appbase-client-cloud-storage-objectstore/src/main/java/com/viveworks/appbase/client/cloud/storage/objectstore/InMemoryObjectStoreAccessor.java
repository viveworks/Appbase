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
import reactor.core.publisher.Sinks;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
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

    static final int DEFAULT_MAX_ACTIVE_MULTIPART_UPLOADS = 128;
    static final Duration DEFAULT_MULTIPART_SESSION_TTL = Duration.ofMinutes(15);
    static final Duration MULTIPART_CLEANUP_TIMEOUT = Duration.ofSeconds(5);

    private final Map<String, StoredObject> objects = new ConcurrentHashMap<>();
    private final Map<String, MultipartSession> multipartSessions = new ConcurrentHashMap<>();
    private final AtomicInteger activePartBuffers = new AtomicInteger();
    private final AtomicBoolean failNextAbortAfterAdmission = new AtomicBoolean();
    private final AtomicReference<PartCommitGate> nextPartCommitGate = new AtomicReference<>();
    private final int maxActiveMultipartUploads;
    private final int maxConcurrentPartBuffers;
    private final int maxPartBytes;
    private final int maxSessionBytes;
    private final Duration multipartSessionTtl;
    private final Supplier<Instant> now;

    /** Creates the neutral fake with conservative, finite multipart resource bounds. */
    public InMemoryObjectStoreAccessor() {
        this(
                Instant::now,
                DEFAULT_MULTIPART_SESSION_TTL,
                DEFAULT_MAX_ACTIVE_MULTIPART_UPLOADS,
                MAX_CONCURRENT_MULTIPART_PART_UPLOADS,
                MAX_MULTIPART_PART_BYTES,
                MAX_MULTIPART_OBJECT_BYTES);
    }

    InMemoryObjectStoreAccessor(
            final Supplier<Instant> now,
            final Duration multipartSessionTtl,
            final int maxActiveMultipartUploads,
            final int maxConcurrentPartBuffers,
            final int maxPartBytes,
            final int maxSessionBytes)
    {
        this.now = AppbaseUtil.notNull(now, "now");
        this.multipartSessionTtl = AppbaseUtil.notNull(multipartSessionTtl, "multipartSessionTtl");
        if (multipartSessionTtl.isZero() || multipartSessionTtl.isNegative()) {
            throw new IllegalArgumentException("multipartSessionTtl must be positive");
        }
        if (maxActiveMultipartUploads < 1 || maxConcurrentPartBuffers < 1 ||
                maxPartBytes < 1 || maxSessionBytes < maxPartBytes)
        {
            throw new IllegalArgumentException("multipart resource bounds are invalid");
        }
        this.maxActiveMultipartUploads = maxActiveMultipartUploads;
        this.maxConcurrentPartBuffers = maxConcurrentPartBuffers;
        this.maxPartBytes = maxPartBytes;
        this.maxSessionBytes = maxSessionBytes;
    }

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

    @Override
    public Mono<MultipartUpload> beginMultipartUpload(
            final String op, final String key, final PutCondition condition)
    {
        SafeIdentifiers.require(op, "op");
        ObjectKeys.requireValid(key);
        AppbaseUtil.notNull(condition, "condition");
        return Mono.fromSupplier(() -> {
            final MultipartUpload upload = MultipartUpload.of(UUID.randomUUID().toString(), key);
            synchronized (multipartSessions) {
                purgeExpiredSessions();
                if (multipartSessions.size() >= maxActiveMultipartUploads) {
                    throw ObjectStoreException.multipartLimitExceeded(op);
                }
                multipartSessions.put(
                        upload.getUploadId(),
                        new MultipartSession(
                                key, condition, now.get().plus(multipartSessionTtl), maxSessionBytes));
            }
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
        final MultipartPart partShape = new MultipartPart(partNumber, "pending");
        return Mono.defer(() -> {
            final MultipartSession session = requireMultipartSession(op, upload);
            acquirePartBuffer(op);
            try {
                session.beginPart(op);
            } catch (final ObjectStoreException failure) {
                activePartBuffers.decrementAndGet();
                throw failure;
            }
            return content
                    .limitRate(1)
                    .takeUntilOther(session.abortSignal())
                    .collect(
                            () -> new BoundedPartBuffer(op, maxPartBytes),
                            BoundedPartBuffer::append)
                    .flatMap(buffer -> {
                        awaitPartCommitGate();
                        final Optional<MultipartPart> stored =
                                session.storePartIfActive(op, partShape.getPartNumber(), buffer);
                        signalPartCommitAttempted();
                        return Mono.justOrEmpty(stored);
                    })
                    .onErrorMap(
                            error -> !(error instanceof ObjectStoreException),
                            error -> ObjectStoreException.operationFailed(op, upload.getKey(), error))
                    .doOnError(ignored -> session.abort())
                    .doOnCancel(session::abort)
                    .doFinally(ignored -> {
                        finishPart(upload, session);
                        activePartBuffers.decrementAndGet();
                    });
        });
    }

    @Override
    public Mono<Void> completeMultipartUpload(
            final String op, final MultipartUpload upload, final List<MultipartPart> parts)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(upload, "upload");
        final List<MultipartPart> immutableParts = List.copyOf(AppbaseUtil.notNull(parts, "parts"));
        return Mono.defer(() -> {
            final MultipartSession session = requireMultipartSession(op, upload);
            synchronized (session) {
                final byte[] content = session.assemble(op, immutableParts);
                final StoredObject candidate = new StoredObject(content, etagOf(content), Instant.now());
                final AtomicBoolean preconditionFailed = new AtomicBoolean(false);
                objects.compute(session.getKey(), (ignoredKey, existing) -> {
                    if (!conditionMatches(session.getCondition(), existing)) {
                        preconditionFailed.set(true);
                        return existing;
                    }
                    return candidate;
                });
                if (preconditionFailed.get()) {
                    session.abort();
                    multipartSessions.remove(upload.getUploadId(), session);
                    return Mono.error(ObjectStoreException.preconditionFailed(op, session.getKey()));
                }
                session.finish();
                multipartSessions.remove(upload.getUploadId(), session);
            }
            return Mono.empty();
        });
    }

    @Override
    public Mono<Void> abortMultipartUpload(final String op, final MultipartUpload upload) {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(upload, "upload");
        return Mono.defer(() -> {
            final MultipartSession session = multipartSessions.get(upload.getUploadId());
            if (session == null) {
                return Mono.empty();
            }
            if (!session.getKey().equals(upload.getKey())) {
                return Mono.error(ObjectStoreException.multipartRejected(op));
            }
            if (failNextAbortAfterAdmission.compareAndSet(true, false)) {
                return Mono.error(ObjectStoreException.operationFailed(
                        op, session.getKey(), new IllegalStateException("injected cleanup failure")));
            }
            return session.abort().doOnSuccess(ignored -> multipartSessions.remove(upload.getUploadId(), session));
        });
    }

    void failNextAbortAfterAdmissionForTest() {
        if (!failNextAbortAfterAdmission.compareAndSet(false, true)) {
            throw new IllegalStateException("an abort failure is already armed");
        }
    }

    void pauseNextPartCommitForTest(
            final CountDownLatch commitReady,
            final CountDownLatch releaseCommit,
            final CountDownLatch commitAttempted)
    {
        final PartCommitGate gate = new PartCommitGate(commitReady, releaseCommit, commitAttempted);
        if (!nextPartCommitGate.compareAndSet(null, gate)) {
            throw new IllegalStateException("a part commit gate is already armed");
        }
    }

    @Override
    public void close() {
        Flux.fromIterable(List.copyOf(multipartSessions.values()))
                .flatMap(MultipartSession::abort)
                .then()
                .block(MULTIPART_CLEANUP_TIMEOUT);
        multipartSessions.clear();
    }

    private void finishPart(final MultipartUpload upload, final MultipartSession session) {
        session.finishPart();
        if (session.isTerminal()) {
            multipartSessions.remove(upload.getUploadId(), session);
        }
    }

    private void acquirePartBuffer(final String op) {
        final int active = activePartBuffers.incrementAndGet();
        if (active > maxConcurrentPartBuffers) {
            activePartBuffers.decrementAndGet();
            throw ObjectStoreException.multipartLimitExceeded(op);
        }
    }

    private void awaitPartCommitGate() {
        final PartCommitGate gate = nextPartCommitGate.get();
        if (gate != null) {
            gate.awaitRelease();
        }
    }

    private void signalPartCommitAttempted() {
        final PartCommitGate gate = nextPartCommitGate.getAndSet(null);
        if (gate != null) {
            gate.signalAttempted();
        }
    }

    private MultipartSession requireMultipartSession(final String op, final MultipartUpload upload) {
        final MultipartSession session = multipartSessions.get(upload.getUploadId());
        if (session == null || !session.getKey().equals(upload.getKey())) {
            throw ObjectStoreException.multipartRejected(op);
        }
        if (session.isExpired(now.get())) {
            session.abort();
            if (session.isTerminal()) {
                multipartSessions.remove(upload.getUploadId(), session);
            }
            throw ObjectStoreException.multipartRejected(op);
        }
        return session;
    }

    private void purgeExpiredSessions() {
        multipartSessions.forEach((uploadId, session) -> {
            if (session.isExpired(now.get())) {
                session.abort();
                if (session.isTerminal()) {
                    multipartSessions.remove(uploadId, session);
                }
            }
        });
    }

    private static boolean conditionMatches(final PutCondition condition, final StoredObject existing) {
        if (condition.isIfAbsent()) {
            return existing == null;
        }
        return condition.getExpectedEtag().isEmpty() ||
                existing != null && existing.getEtag().equals(condition.getExpectedEtag().get());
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

    private static final class PartCommitGate {

        private final CountDownLatch commitAttempted;
        private final CountDownLatch commitReady;
        private final CountDownLatch releaseCommit;

        PartCommitGate(
                final CountDownLatch commitReady,
                final CountDownLatch releaseCommit,
                final CountDownLatch commitAttempted)
        {
            this.commitReady = AppbaseUtil.notNull(commitReady, "commitReady");
            this.releaseCommit = AppbaseUtil.notNull(releaseCommit, "releaseCommit");
            this.commitAttempted = AppbaseUtil.notNull(commitAttempted, "commitAttempted");
        }

        void awaitRelease() {
            commitReady.countDown();
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            boolean interrupted = false;
            try {
                while (releaseCommit.getCount() != 0) {
                    final long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        throw new IllegalStateException("timed out awaiting part commit release");
                    }
                    try {
                        releaseCommit.await(remaining, TimeUnit.NANOSECONDS);
                    } catch (final InterruptedException cancellationInterrupt) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        void signalAttempted() {
            commitAttempted.countDown();
        }
    }

    private static final class MultipartSession {

        private enum State { ACTIVE, ABORTING, TERMINAL, COMPLETED }

        private final Sinks.One<Void> abortSignal = Sinks.one();
        private final PutCondition condition;
        private final Sinks.One<Void> drained = Sinks.one();
        private final Instant expiresAt;
        private final String key;
        private final int maxSessionBytes;
        private final Map<Integer, StoredPart> parts = new ConcurrentHashMap<>();
        private int inFlight;
        private long retainedBytes;
        private State state = State.ACTIVE;

        MultipartSession(
                final String key,
                final PutCondition condition,
                final Instant expiresAt,
                final int maxSessionBytes)
        {
            this.key = key;
            this.condition = condition;
            this.expiresAt = expiresAt;
            this.maxSessionBytes = maxSessionBytes;
        }

        synchronized void beginPart(final String op) {
            requireActive(op);
            inFlight++;
        }

        synchronized Optional<MultipartPart> storePartIfActive(
                final String op, final int partNumber, final BoundedPartBuffer content)
        {
            if (state != State.ACTIVE) {
                return Optional.empty();
            }
            final String completionToken = content.completionToken();
            final StoredPart replacement = new StoredPart(content.chunks(), content.length(), completionToken);
            final StoredPart existing = parts.get(partNumber);
            final long replacedBytes = existing == null ? 0L : existing.getLength();
            final long candidateBytes = retainedBytes - replacedBytes + content.length();
            if (candidateBytes > maxSessionBytes) {
                throw ObjectStoreException.multipartLimitExceeded(op);
            }
            parts.put(partNumber, replacement);
            retainedBytes = candidateBytes;
            return Optional.of(new MultipartPart(partNumber, completionToken));
        }

        synchronized byte[] assemble(final String op, final List<MultipartPart> receipts) {
            requireActive(op);
            if (inFlight != 0 || receipts.isEmpty()) {
                throw ObjectStoreException.multipartRejected(op);
            }
            final ByteArrayOutputStream assembled = new ByteArrayOutputStream();
            int previousPartNumber = 0;
            for (int index = 0; index < receipts.size(); index++) {
                final MultipartPart receipt = receipts.get(index);
                if (receipt == null || receipt.getPartNumber() <= previousPartNumber) {
                    throw ObjectStoreException.multipartRejected(op);
                }
                final StoredPart stored = parts.get(receipt.getPartNumber());
                if (stored == null || !stored.getCompletionToken().equals(receipt.getCompletionToken())) {
                    throw ObjectStoreException.multipartRejected(op);
                }
                if (index < receipts.size() - 1 &&
                        stored.getLength() < MIN_MULTIPART_NON_FINAL_PART_BYTES)
                {
                    throw ObjectStoreException.multipartRejected(op);
                }
                stored.writeTo(assembled);
                previousPartNumber = receipt.getPartNumber();
            }
            return assembled.toByteArray();
        }

        synchronized Mono<Void> abort() {
            if (state == State.COMPLETED || state == State.TERMINAL) {
                return Mono.empty();
            }
            if (state == State.ACTIVE) {
                state = State.ABORTING;
                clearParts();
                abortSignal.tryEmitEmpty();
            }
            if (inFlight == 0) {
                state = State.TERMINAL;
                drained.tryEmitEmpty();
                return Mono.empty();
            }
            return drained.asMono();
        }

        synchronized void finish() {
            state = State.COMPLETED;
            clearParts();
        }

        synchronized void finishPart() {
            if (inFlight > 0) {
                inFlight--;
            }
            if (state == State.ABORTING && inFlight == 0) {
                state = State.TERMINAL;
                drained.tryEmitEmpty();
            }
        }

        Mono<Void> abortSignal() {
            return abortSignal.asMono();
        }

        synchronized boolean isExpired(final Instant instant) {
            return !instant.isBefore(expiresAt);
        }

        synchronized boolean isTerminal() {
            return state == State.TERMINAL || state == State.COMPLETED;
        }

        private void requireActive(final String op) {
            if (state != State.ACTIVE) {
                throw ObjectStoreException.multipartRejected(op);
            }
        }

        private void clearParts() {
            parts.clear();
            retainedBytes = 0L;
        }

        PutCondition getCondition() {
            return condition;
        }

        String getKey() {
            return key;
        }
    }

    private static final class StoredPart {

        private final List<byte[]> chunks;
        private final String completionToken;
        private final long length;

        StoredPart(final List<byte[]> chunks, final long length, final String completionToken) {
            this.chunks = chunks;
            this.length = length;
            this.completionToken = completionToken;
        }

        long getLength() {
            return length;
        }

        String getCompletionToken() {
            return completionToken;
        }

        void writeTo(final ByteArrayOutputStream target) {
            chunks.forEach(chunk -> target.write(chunk, 0, chunk.length));
        }
    }

    private static final class BoundedPartBuffer {

        private final List<byte[]> chunks = new ArrayList<>();
        private final int maxBytes;
        private final String op;
        private long length;

        BoundedPartBuffer(final String op, final int maxBytes) {
            this.op = op;
            this.maxBytes = maxBytes;
        }

        void append(final ByteBuffer buffer) {
            final int chunkLength = buffer.remaining();
            if (length + chunkLength > maxBytes) {
                throw ObjectStoreException.multipartLimitExceeded(op);
            }
            final byte[] chunk = new byte[chunkLength];
            buffer.get(chunk);
            chunks.add(chunk);
            length += chunkLength;
        }

        List<byte[]> chunks() {
            return List.copyOf(chunks);
        }

        long length() {
            return length;
        }

        String completionToken() {
            try {
                final MessageDigest digest = MessageDigest.getInstance("SHA-256");
                chunks.forEach(digest::update);
                return HexFormat.of().formatHex(digest.digest());
            } catch (final NoSuchAlgorithmException noSuchAlgorithm) {
                throw new IllegalStateException("SHA-256 must always be available", noSuchAlgorithm);
            }
        }
    }
}
