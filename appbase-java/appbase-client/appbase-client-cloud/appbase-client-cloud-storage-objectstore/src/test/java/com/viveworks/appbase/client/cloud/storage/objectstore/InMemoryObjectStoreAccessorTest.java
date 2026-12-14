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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the shared {@link ObjectStoreAccessorContractTest} against {@link
 * InMemoryObjectStoreAccessor}, plus a couple of implementation-specific checks the neutral
 * contract (deliberately provider-agnostic) does not cover.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class InMemoryObjectStoreAccessorTest extends ObjectStoreAccessorContractTest {

    @Override
    protected ObjectStoreAccessor accessor() {
        return new InMemoryObjectStoreAccessor();
    }

    @Override
    protected void failNextCleanupAfterAdmission(final ObjectStoreAccessor accessor) {
        ((InMemoryObjectStoreAccessor) accessor).failNextAbortAfterAdmissionForTest();
    }

    @Override
    protected void pauseNextPartCommit(
            final ObjectStoreAccessor accessor,
            final CountDownLatch commitReady,
            final CountDownLatch releaseCommit,
            final CountDownLatch commitAttempted)
    {
        ((InMemoryObjectStoreAccessor) accessor).pauseNextPartCommitForTest(
                commitReady, releaseCommit, commitAttempted);
    }

    @Test
    void twoAccessorInstancesDoNotShareState() {
        final InMemoryObjectStoreAccessor a = new InMemoryObjectStoreAccessor();
        final InMemoryObjectStoreAccessor b = new InMemoryObjectStoreAccessor();

        a.put("put", "k", Flux.just(ByteBuffer.wrap("only in a".getBytes(StandardCharsets.UTF_8))))
                .block(Duration.ofSeconds(5));

        Assertions.assertThrows(ObjectStoreException.class, () -> b.get("get", "k").block(Duration.ofSeconds(5)));
    }

    @Test
    void getRangeBeyondTheObjectLengthFailsRatherThanReturningEmptyBytes() {
        final InMemoryObjectStoreAccessor accessor = new InMemoryObjectStoreAccessor();
        accessor.put("put", "k", Flux.just(ByteBuffer.wrap("short".getBytes(StandardCharsets.UTF_8))))
                .block(Duration.ofSeconds(5));

        Assertions.assertThrows(ObjectStoreException.class,
                () -> accessor.get("get", "k", ByteRange.from(100)).block(Duration.ofSeconds(5)));
    }

    @Test
    void multipartSessionCapacityIsFiniteAndExpiredSessionsAreReclaimed() {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-14T00:00:00Z"));
        final InMemoryObjectStoreAccessor accessor =
                new InMemoryObjectStoreAccessor(now::get, Duration.ofSeconds(10), 1, 1, 4, 6);
        accessor.beginMultipartUpload("begin", "first", PutCondition.always()).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.beginMultipartUpload("begin", "second", PutCondition.always()))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));

        now.set(now.get().plusSeconds(10));
        StepVerifier.create(accessor.beginMultipartUpload("begin", "second", PutCondition.always()))
                .expectNextCount(1)
                .verifyComplete();
    }

    @Test
    void multipartPartAndSessionByteBoundsFailClosedAndAbortTheSession() {
        final InMemoryObjectStoreAccessor accessor = new InMemoryObjectStoreAccessor(
                Instant::now, Duration.ofMinutes(1), 2, 1, 4, 6);
        final MultipartUpload oversizedPart = accessor.beginMultipartUpload(
                "begin", "oversized-part", PutCondition.always()).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.uploadPart(
                        "part", oversizedPart, 1, Flux.just(ByteBuffer.wrap(new byte[5]))))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart(
                        "part", oversizedPart, 1, Flux.just(ByteBuffer.wrap(new byte[1]))))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));

        final MultipartUpload oversizedSession = accessor.beginMultipartUpload(
                "begin", "oversized-session", PutCondition.always()).block(Duration.ofSeconds(5));
        accessor.uploadPart("part", oversizedSession, 1, Flux.just(ByteBuffer.wrap(new byte[4])))
                .block(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart(
                        "part", oversizedSession, 2, Flux.just(ByteBuffer.wrap(new byte[3]))))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart(
                        "part", oversizedSession, 2, Flux.just(ByteBuffer.wrap(new byte[1]))))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void multipartConcurrentBufferAdmissionIsFiniteAndReleasedOnCancellation() {
        final InMemoryObjectStoreAccessor accessor = new InMemoryObjectStoreAccessor(
                Instant::now, Duration.ofMinutes(1), 2, 1, 4, 6);
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "concurrent-buffers", PutCondition.always()).block(Duration.ofSeconds(5));
        final Disposable first = accessor.uploadPart("part", upload, 1, Flux.never()).subscribe();

        StepVerifier.create(accessor.uploadPart(
                        "part", upload, 2, Flux.just(ByteBuffer.wrap(new byte[1]))))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));

        first.dispose();
        final MultipartUpload next = accessor.beginMultipartUpload(
                "begin", "released-buffer", PutCondition.always()).block(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart(
                        "part", next, 1, Flux.just(ByteBuffer.wrap(new byte[1]))))
                .expectNextCount(1)
                .verifyComplete();
    }
}
