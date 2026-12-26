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
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Small, reusable live-backend conformance contract for every provider leaf. The exhaustive
 * state-machine contract remains in {@link ObjectStoreAccessorContractTest}; this subset is safe
 * to run against a provider emulator and proves the common portable operations without assuming
 * provider-specific administration or failure injection hooks.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public abstract class ObjectStoreLeafConformanceTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final int MULTIPART_CHUNK_BYTES = 64 * 1024;

    protected abstract ObjectStoreAccessor accessor();

    @Test
    void providerLeafRoundTripsRangesAndDeletes() throws Exception {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("round-trip");
        try {
            StepVerifier.create(accessor.put("put", key, bodyOf("provider-neutral")))
                    .verifyComplete();

            final InputStream whole = accessor.get("get", key).block(TIMEOUT);
            final InputStream range = accessor.get("range", key, ByteRange.of(9, 15)).block(TIMEOUT);
            Assertions.assertNotNull(whole);
            Assertions.assertNotNull(range);
            Assertions.assertEquals("provider-neutral", readAll(whole));
            Assertions.assertEquals("neutral", readAll(range));

            StepVerifier.create(accessor.delete("delete", key)).verifyComplete();
            StepVerifier.create(accessor.get("get-missing", key))
                    .expectError(ObjectStoreException.class)
                    .verify(TIMEOUT);
        } finally {
            cleanup(accessor, key);
        }
    }

    @Test
    void providerLeafHonorsConditionalCreateAndReplace() throws Exception {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("conditional");
        try {
            StepVerifier.create(accessor.put(
                            "create", key, bodyOf("first"), PutCondition.ifAbsent()))
                    .verifyComplete();
            StepVerifier.create(accessor.put(
                            "duplicate", key, bodyOf("second"), PutCondition.ifAbsent()))
                    .expectError(ObjectStoreException.class)
                    .verify(TIMEOUT);

            final String currentEtag = accessor.list("list", key)
                    .blockFirst(TIMEOUT).getEtag();
            StepVerifier.create(accessor.put(
                            "replace", key, bodyOf("replaced"), PutCondition.ifMatch(currentEtag)))
                    .verifyComplete();

            final InputStream result = accessor.get("get", key).block(TIMEOUT);
            Assertions.assertNotNull(result);
            Assertions.assertEquals("replaced", readAll(result));
        } finally {
            cleanup(accessor, key);
        }
    }

    @Test
    void providerLeafMapsMissingObjectsToTheNeutralFailure() {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("missing");

        StepVerifier.create(accessor.get("get-missing", key))
                .expectError(ObjectStoreException.class)
                .verify(TIMEOUT);
    }

    @Test
    void providerLeafPaginatesWithOpaqueCursorsAndMatchesTheFullListing() {
        final ObjectStoreAccessor accessor = accessor();
        final String prefix = uniqueKey("pagination") + '/';
        final String firstKey = prefix + "first";
        final String secondKey = prefix + "second";
        try {
            accessor.put("put-first", firstKey, bodyOf("first")).block(TIMEOUT);
            accessor.put("put-second", secondKey, bodyOf("second")).block(TIMEOUT);

            final ListPage firstPage = accessor.listPage(
                    "first-page", prefix, Optional.empty(), 1).block(TIMEOUT);
            Assertions.assertNotNull(firstPage);
            Assertions.assertEquals(1, firstPage.getBlobs().size());
            Assertions.assertTrue(firstPage.getNextCursor().isPresent());

            final ListPage secondPage = accessor.listPage(
                    "second-page", prefix, firstPage.getNextCursor(), 1).block(TIMEOUT);
            Assertions.assertNotNull(secondPage);
            Assertions.assertEquals(1, secondPage.getBlobs().size());
            Assertions.assertTrue(secondPage.getNextCursor().isEmpty());

            final Set<String> pagedKeys = Set.of(
                    firstPage.getBlobs().get(0).getKey(),
                    secondPage.getBlobs().get(0).getKey());
            Assertions.assertEquals(Set.of(firstKey, secondKey), pagedKeys);

            final List<String> streamedKeys = accessor.list("list-all", prefix)
                    .map(Blob::getKey)
                    .collectList()
                    .block(TIMEOUT);
            Assertions.assertNotNull(streamedKeys);
            Assertions.assertEquals(Set.of(firstKey, secondKey), Set.copyOf(streamedKeys));
        } finally {
            cleanup(accessor, firstKey);
            cleanup(accessor, secondKey);
        }
    }

    @Test
    void providerLeafMultipartPreservesChunkedContentIntegrity() throws Exception {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("multipart-integrity");
        MultipartUpload upload = null;
        try {
            final byte[] firstPart = new byte[ObjectStoreAccessor.MIN_MULTIPART_NON_FINAL_PART_BYTES];
            Arrays.fill(firstPart, (byte) 'a');
            final byte[] finalPart = "provider-neutral-final-part".getBytes(StandardCharsets.UTF_8);
            final byte[] expected = Arrays.copyOf(firstPart, firstPart.length + finalPart.length);
            System.arraycopy(finalPart, 0, expected, firstPart.length, finalPart.length);

            upload = accessor.beginMultipartUpload(
                    "begin", key, PutCondition.always()).block(TIMEOUT);
            Assertions.assertNotNull(upload);
            final MultipartPart firstReceipt = accessor.uploadPart(
                    "part-one", upload, 1, chunkedBody(firstPart)).block(TIMEOUT);
            final MultipartPart finalReceipt = accessor.uploadPart(
                    "part-two", upload, 2, chunkedBody(finalPart)).block(TIMEOUT);
            Assertions.assertNotNull(firstReceipt);
            Assertions.assertNotNull(finalReceipt);

            accessor.completeMultipartUpload(
                    "complete", upload, List.of(firstReceipt, finalReceipt)).block(TIMEOUT);

            final InputStream result = accessor.get("get", key).block(TIMEOUT);
            Assertions.assertNotNull(result);
            Assertions.assertArrayEquals(expected, result.readAllBytes());
        } finally {
            cleanupMultipart(accessor, upload);
            cleanup(accessor, key);
        }
    }

    @Test
    void providerLeafMultipartAbortIsIdempotentAndPublishesNothing() {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("multipart-abort");
        MultipartUpload upload = null;
        try {
            upload = accessor.beginMultipartUpload(
                    "begin", key, PutCondition.always()).block(TIMEOUT);
            Assertions.assertNotNull(upload);
            final MultipartPart receipt = accessor.uploadPart(
                    "part", upload, 1, bodyOf("never-published")).block(TIMEOUT);
            Assertions.assertNotNull(receipt);

            StepVerifier.create(accessor.abortMultipartUpload("abort", upload))
                    .verifyComplete();
            StepVerifier.create(accessor.abortMultipartUpload("abort-again", upload))
                    .verifyComplete();
            StepVerifier.create(accessor.get("get-aborted", key))
                    .expectError(ObjectStoreException.class)
                    .verify(TIMEOUT);
        } finally {
            cleanupMultipart(accessor, upload);
            cleanup(accessor, key);
        }
    }

    @Test
    void providerLeafMultipartAbortCancelsAndDrainsInFlightContent() {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("multipart-cancel");
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", key, PutCondition.always()).block(TIMEOUT);
        Assertions.assertNotNull(upload);
        final AtomicBoolean cancelled = new AtomicBoolean();
        accessor.uploadPart(
                        "part",
                        upload,
                        1,
                        Flux.<ByteBuffer>never().doOnCancel(() -> cancelled.set(true)))
                .subscribe(ignored -> { }, ignored -> { });

        StepVerifier.create(accessor.abortMultipartUpload("abort", upload))
                .verifyComplete();

        Assertions.assertTrue(cancelled.get(), "abort must cancel and drain in-flight content");
        StepVerifier.create(accessor.uploadPart("late-part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(TIMEOUT);
        cleanup(accessor, key);
    }

    @Test
    void providerLeafMultipartPartRequestsOneBufferAtATime() {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("multipart-backpressure");
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", key, PutCondition.always()).block(TIMEOUT);
        Assertions.assertNotNull(upload);
        final AtomicLong maximumRequest = new AtomicLong();
        final Flux<ByteBuffer> content = Flux.just(
                        ByteBuffer.wrap(new byte[] {1}),
                        ByteBuffer.wrap(new byte[] {2}),
                        ByteBuffer.wrap(new byte[] {3}))
                .doOnRequest(request -> maximumRequest.accumulateAndGet(request, Math::max));

        final MultipartPart receipt = accessor.uploadPart(
                "part", upload, 1, content).block(TIMEOUT);

        Assertions.assertNotNull(receipt);
        Assertions.assertTrue(
                maximumRequest.get() <= 1L,
                () -> "expected one-at-a-time demand, got " + maximumRequest.get());
        cleanupMultipart(accessor, upload);
        cleanup(accessor, key);
    }

    @Test
    void providerLeafSanitizesPartSourceFailureAndRejectsLateContent() {
        final ObjectStoreAccessor accessor = accessor();
        final String key = uniqueKey("multipart-source-failure");
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", key, PutCondition.always()).block(TIMEOUT);
        Assertions.assertNotNull(upload);

        StepVerifier.create(accessor.uploadPart(
                        "part",
                        upload,
                        1,
                        Flux.error(new IllegalStateException("provider-secret"))))
                .expectErrorSatisfies(error -> {
                    Assertions.assertInstanceOf(ObjectStoreException.class, error);
                    Assertions.assertFalse(error.getMessage().contains("provider-secret"));
                })
                .verify(TIMEOUT);
        StepVerifier.create(accessor.uploadPart("late-part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(TIMEOUT);
        cleanupMultipart(accessor, upload);
        cleanup(accessor, key);
    }

    private static Flux<ByteBuffer> bodyOf(final String text) {
        return Flux.just(ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static Flux<ByteBuffer> chunkedBody(final byte[] content) {
        final int chunkCount = (content.length + MULTIPART_CHUNK_BYTES - 1) /
                MULTIPART_CHUNK_BYTES;
        return Flux.range(0, chunkCount)
                .map(index -> {
                    final int offset = index * MULTIPART_CHUNK_BYTES;
                    final int length = Math.min(MULTIPART_CHUNK_BYTES, content.length - offset);
                    return ByteBuffer.wrap(content, offset, length).slice();
                });
    }

    private static String readAll(final InputStream input) throws Exception {
        return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static String uniqueKey(final String scenario) {
        return "object-store-contract/" + scenario + '/' + UUID.randomUUID();
    }

    private static void cleanup(final ObjectStoreAccessor accessor, final String key) {
        accessor.delete("cleanup", key)
                .onErrorResume(ignored -> reactor.core.publisher.Mono.empty())
                .block(TIMEOUT);
    }

    private static void cleanupMultipart(
            final ObjectStoreAccessor accessor, final MultipartUpload upload)
    {
        if (upload != null) {
            accessor.abortMultipartUpload("cleanup-multipart", upload)
                    .onErrorResume(ignored -> reactor.core.publisher.Mono.empty())
                    .block(TIMEOUT);
        }
    }
}
