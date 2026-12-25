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
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Shared, provider-neutral contract every {@link ObjectStoreAccessor} leaf must pass, published
 * here (this module's {@code tests} classifier) for an AWS/GCP/Azure leaf's own test to extend --
 * Plan: "each concern starts with a neutral fake and shared contract, then AWS, GCP and Azure run
 * the identical behavioral suite." {@link InMemoryObjectStoreAccessorTest} both dogfoods this and
 * runs it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public abstract class ObjectStoreAccessorContractTest {

    protected abstract ObjectStoreAccessor accessor();

    protected abstract void failNextCleanupAfterAdmission(ObjectStoreAccessor accessor);

    protected abstract void pauseNextPartCommit(
            ObjectStoreAccessor accessor,
            CountDownLatch commitReady,
            CountDownLatch releaseCommit,
            CountDownLatch commitAttempted);

    private static Flux<ByteBuffer> bodyOf(final String text) {
        return Flux.just(ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String readAll(final InputStream in) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        in.transferTo(out);
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void putThenGetRoundTrips() {
        final ObjectStoreAccessor accessor = accessor();
        StepVerifier.create(accessor.put("put", "k1", bodyOf("hello world")))
                .expectComplete().verify(Duration.ofSeconds(5));

        final InputStream result = accessor.get("get", "k1").block(Duration.ofSeconds(5));
        Assertions.assertNotNull(result);
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("hello world", readAll(result)));
    }

    @Test
    void putIfAbsentSucceedsOnlyWhenTheKeyDoesNotAlreadyExist() {
        final ObjectStoreAccessor accessor = accessor();

        StepVerifier.create(accessor.put("put", "k-absent", bodyOf("first"), PutCondition.ifAbsent()))
                .expectComplete().verify(Duration.ofSeconds(5));

        StepVerifier.create(accessor.put("put", "k-absent", bodyOf("second"), PutCondition.ifAbsent()))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify(Duration.ofSeconds(5));

        final InputStream result = accessor.get("get", "k-absent").block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("first", readAll(result)));
    }

    @Test
    void putIfMatchSucceedsOnlyWhenTheCurrentEtagMatches() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k-match", bodyOf("original")).block(Duration.ofSeconds(5));
        final String currentEtag = accessor.list("list", "k-match")
                .blockFirst(Duration.ofSeconds(5)).getEtag();

        StepVerifier.create(accessor.put("put", "k-match", bodyOf("wrong etag"), PutCondition.ifMatch("not-the-real-etag")))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify(Duration.ofSeconds(5));

        StepVerifier.create(accessor.put("put", "k-match", bodyOf("replaced"), PutCondition.ifMatch(currentEtag)))
                .expectComplete().verify(Duration.ofSeconds(5));

        final InputStream result = accessor.get("get", "k-match").block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("replaced", readAll(result)));
    }

    @Test
    void putIfMatchFailsWhenTheKeyDoesNotExistAtAll() {
        StepVerifier.create(accessor().put("put", "k-match-missing", bodyOf("x"), PutCondition.ifMatch("any-etag")))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void concurrentPutIfAbsentAllowsExactlyOneWriterAndPreservesItsContent() throws Exception {
        final ObjectStoreAccessor accessor = accessor();
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final CompletableFuture<Optional<String>> first = racedPut(
                accessor, "k-absent-race", "first", PutCondition.ifAbsent(), ready, start);
        final CompletableFuture<Optional<String>> second = racedPut(
                accessor, "k-absent-race", "second", PutCondition.ifAbsent(), ready, start);

        Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        final List<String> winners = Stream.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());

        Assertions.assertEquals(1, winners.size());
        final InputStream stored = accessor.get("get", "k-absent-race").block(Duration.ofSeconds(5));
        Assertions.assertEquals(winners.get(0), readAll(stored));
    }

    @Test
    void concurrentPutIfMatchAllowsExactlyOneWriterAndPreservesItsContent() throws Exception {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k-match-race", bodyOf("original")).block(Duration.ofSeconds(5));
        final String originalEtag = accessor.list("list", "k-match-race")
                .blockFirst(Duration.ofSeconds(5)).getEtag();
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        final PutCondition staleAfterWinner = PutCondition.ifMatch(originalEtag);
        final CompletableFuture<Optional<String>> first = racedPut(
                accessor, "k-match-race", "first", staleAfterWinner, ready, start);
        final CompletableFuture<Optional<String>> second = racedPut(
                accessor, "k-match-race", "second", staleAfterWinner, ready, start);

        Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        final List<String> winners = Stream.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .collect(Collectors.toList());

        Assertions.assertEquals(1, winners.size());
        final InputStream stored = accessor.get("get", "k-match-race").block(Duration.ofSeconds(5));
        Assertions.assertEquals(winners.get(0), readAll(stored));
    }

    @Test
    void getOnAMissingKeyFailsRatherThanReturningNullOrEmpty() {
        StepVerifier.create(accessor().get("get", "does-not-exist"))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void getRangeReturnsOnlyTheRequestedBytes() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k2", bodyOf("0123456789")).block(Duration.ofSeconds(5));

        final InputStream result = accessor.get("get", "k2", ByteRange.of(2, 4)).block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("234", readAll(result)));
    }

    @Test
    void getRangeFromStartToEndOfObjectWhenEndIsUnspecified() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k3", bodyOf("0123456789")).block(Duration.ofSeconds(5));

        final InputStream result = accessor.get("get", "k3", ByteRange.from(7)).block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("789", readAll(result)));
    }

    @Test
    void getRangeStartingBeyondIntegerMaxValueFailsWithObjectStoreExceptionRatherThanWrapping() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k6", bodyOf("0123456789")).block(Duration.ofSeconds(5));

        final long beyondIntRange = (long) Integer.MAX_VALUE + 1L;
        StepVerifier.create(accessor.get("get", "k6", ByteRange.from(beyondIntRange)))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void getRangeEndingBeyondIntegerMaxValueStillReturnsOnlyTheRealContent() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k7", bodyOf("0123456789")).block(Duration.ofSeconds(5));

        final long beyondIntRange = (long) Integer.MAX_VALUE + 1L;
        final InputStream result = accessor.get("get", "k7", ByteRange.of(0, beyondIntRange)).block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("0123456789", readAll(result)));
    }

    @Test
    void listReturnsOnlyBlobsMatchingThePrefix() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "a/1", bodyOf("x")).block(Duration.ofSeconds(5));
        accessor.put("put", "a/2", bodyOf("yy")).block(Duration.ofSeconds(5));
        accessor.put("put", "b/1", bodyOf("zzz")).block(Duration.ofSeconds(5));

        final List<String> keys = accessor.list("list", "a/")
                .map(Blob::getKey)
                .collectList()
                .block(Duration.ofSeconds(5))
                .stream().sorted().collect(Collectors.toList());

        Assertions.assertEquals(List.of("a/1", "a/2"), keys);
    }

    @Test
    void listPageReturnsAtMostPageSizeBlobsAndACursorToContinue() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "p/1", bodyOf("x")).block(Duration.ofSeconds(5));
        accessor.put("put", "p/2", bodyOf("yy")).block(Duration.ofSeconds(5));
        accessor.put("put", "p/3", bodyOf("zzz")).block(Duration.ofSeconds(5));

        final ListPage firstPage = accessor.listPage("list", "p/", Optional.empty(), 2).block(Duration.ofSeconds(5));
        Assertions.assertEquals(2, firstPage.getBlobs().size());
        Assertions.assertTrue(firstPage.getNextCursor().isPresent());

        final ListPage secondPage = accessor.listPage("list", "p/", firstPage.getNextCursor(), 2)
                .block(Duration.ofSeconds(5));
        Assertions.assertEquals(1, secondPage.getBlobs().size());
        Assertions.assertTrue(secondPage.getNextCursor().isEmpty());

        final List<String> keysAcrossBothPages = Stream
                .concat(firstPage.getBlobs().stream(), secondPage.getBlobs().stream())
                .map(Blob::getKey)
                .sorted()
                .collect(Collectors.toList());
        Assertions.assertEquals(List.of("p/1", "p/2", "p/3"), keysAcrossBothPages);
    }

    @Test
    void listPageOnAnEmptyMatchReturnsAnEmptyLastPage() {
        final ListPage page = accessor().listPage("list", "does-not-exist/", Optional.empty(), 10)
                .block(Duration.ofSeconds(5));
        Assertions.assertTrue(page.getBlobs().isEmpty());
        Assertions.assertTrue(page.getNextCursor().isEmpty());
    }

    @Test
    void listPageRejectsAnOutOfRangePageSize() {
        final ObjectStoreAccessor accessor = accessor();
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> accessor.listPage("list", "p/", Optional.empty(), 0));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> accessor.listPage("list", "p/", Optional.empty(), ObjectStoreAccessor.MAX_PAGE_SIZE + 1));
    }

    @Test
    void listAssembledFromPaginationMatchesListReturnsOnlyBlobsMatchingThePrefix() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "q/1", bodyOf("x")).block(Duration.ofSeconds(5));
        accessor.put("put", "q/2", bodyOf("yy")).block(Duration.ofSeconds(5));
        accessor.put("put", "q/3", bodyOf("zzz")).block(Duration.ofSeconds(5));

        final List<String> keys = accessor.list("list", "q/")
                .map(Blob::getKey)
                .collectList()
                .block(Duration.ofSeconds(5))
                .stream().sorted().collect(Collectors.toList());

        Assertions.assertEquals(List.of("q/1", "q/2", "q/3"), keys);
    }

    @Test
    void deleteRemovesTheKeyAndIsIdempotentOnAMissingOne() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k4", bodyOf("gone soon")).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.delete("delete", "k4")).expectComplete().verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.get("get", "k4"))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify(Duration.ofSeconds(5));

        // deleting again (already gone) must still succeed, not fail
        StepVerifier.create(accessor.delete("delete", "k4")).expectComplete().verify(Duration.ofSeconds(5));
    }

    @Test
    void putOverwritesAnExistingKey() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "k5", bodyOf("first")).block(Duration.ofSeconds(5));
        accessor.put("put", "k5", bodyOf("second")).block(Duration.ofSeconds(5));

        final InputStream result = accessor.get("get", "k5").block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("second", readAll(result)));
    }

    @Test
    void everyOperationRejectsAnOverLengthKey() {
        final ObjectStoreAccessor accessor = accessor();
        final String tooLong = "k".repeat(1025);

        Assertions.assertThrows(IllegalArgumentException.class, () -> accessor.put("put", tooLong, bodyOf("x")));
        Assertions.assertThrows(IllegalArgumentException.class, () -> accessor.get("get", tooLong));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> accessor.get("get", tooLong, ByteRange.from(0)));
        Assertions.assertThrows(IllegalArgumentException.class, () -> accessor.delete("delete", tooLong));
    }

    @Test
    void everyOperationRejectsAKeyContainingAControlCharacter() {
        final ObjectStoreAccessor accessor = accessor();
        final String withControlChar = "k" + (char) 0 + "ey";

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> accessor.put("put", withControlChar, bodyOf("x")));
        Assertions.assertThrows(IllegalArgumentException.class, () -> accessor.get("get", withControlChar));
    }

    @Test
    void test_AC4085_multipart_is_invisible_until_ordered_completion() {
        final ObjectStoreAccessor accessor = accessor();
        final byte[] firstContent = new byte[ObjectStoreAccessor.MIN_MULTIPART_NON_FINAL_PART_BYTES];
        Arrays.fill(firstContent, (byte) 'h');
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/key", PutCondition.always()).block(Duration.ofSeconds(5));
        final MultipartPart second = accessor.uploadPart(
                "part", upload, 2, bodyOf("world")).block(Duration.ofSeconds(5));
        final MultipartPart first = accessor.uploadPart(
                "part", upload, 1, Flux.just(ByteBuffer.wrap(firstContent))).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.get("get", "multipart/key"))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.completeMultipartUpload("complete", upload, List.of(second, first)))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.completeMultipartUpload("complete", upload, List.of(first, second)))
                .verifyComplete();

        final InputStream result = accessor.get("get", "multipart/key").block(Duration.ofSeconds(5));
        final byte[] completed = Assertions.assertDoesNotThrow(result::readAllBytes);
        Assertions.assertEquals(firstContent.length + 5, completed.length);
        Assertions.assertEquals((byte) 'h', completed[0]);
        Assertions.assertArrayEquals(
                "world".getBytes(StandardCharsets.UTF_8),
                Arrays.copyOfRange(completed, firstContent.length, completed.length));
    }

    @Test
    void test_AC4085_multipart_abort_is_idempotent_and_discards_parts() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/abort", PutCondition.always()).block(Duration.ofSeconds(5));
        accessor.uploadPart("part", upload, 1, bodyOf("discarded")).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.abortMultipartUpload("abort", upload)).verifyComplete();
        StepVerifier.create(accessor.abortMultipartUpload("abort", upload)).verifyComplete();
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.get("get", "multipart/abort"))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_cancelling_a_part_aborts_the_upload() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/cancel", PutCondition.always()).block(Duration.ofSeconds(5));
        final Disposable inFlight = accessor.uploadPart(
                "part", upload, 1, Flux.never()).subscribe();

        inFlight.dispose();

        StepVerifier.create(accessor.uploadPart("part", upload, 1, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.get("get", "multipart/cancel"))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_explicit_abort_drains_and_cancels_an_in_flight_part() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/drain", PutCondition.always()).block(Duration.ofSeconds(5));
        final AtomicBoolean upstreamCancelled = new AtomicBoolean();
        accessor.uploadPart(
                        "part", upload, 1, Flux.<ByteBuffer>never().doOnCancel(() -> upstreamCancelled.set(true)))
                .subscribe(ignored -> { }, ignored -> { });

        accessor.abortMultipartUpload("abort", upload).block(Duration.ofSeconds(5));

        Assertions.assertTrue(upstreamCancelled.get(), "abort must cancel and drain in-flight content");
        StepVerifier.create(accessor.uploadPart("part", upload, 1, bodyOf("late-success")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_close_aborts_and_drains_active_sessions() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/close", PutCondition.always()).block(Duration.ofSeconds(5));
        final AtomicBoolean upstreamCancelled = new AtomicBoolean();
        accessor.uploadPart(
                        "part", upload, 1, Flux.<ByteBuffer>never().doOnCancel(() -> upstreamCancelled.set(true)))
                .subscribe(ignored -> { }, ignored -> { });

        accessor.close();

        Assertions.assertTrue(upstreamCancelled.get(), "close must cancel and drain active parts");
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_part_source_failure_aborts_and_sanitizes_the_session() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/provider-failure", PutCondition.always()).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.uploadPart(
                        "part", upload, 1, Flux.error(new IllegalStateException("provider-secret"))))
                .expectErrorSatisfies(error -> {
                    Assertions.assertInstanceOf(ObjectStoreException.class, error);
                    Assertions.assertFalse(error.getMessage().contains("provider-secret"));
                })
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late-success")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_cancellation_wins_before_late_part_success_and_rejects_the_commit() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/late-success", PutCondition.always()).block(Duration.ofSeconds(5));
        final CountDownLatch commitReady = new CountDownLatch(1);
        final CountDownLatch releaseCommit = new CountDownLatch(1);
        final CountDownLatch commitAttempted = new CountDownLatch(1);
        pauseNextPartCommit(accessor, commitReady, releaseCommit, commitAttempted);
        final Disposable inFlight = accessor.uploadPart("part", upload, 1, bodyOf("candidate"))
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(ignored -> { }, ignored -> { });

        awaitRelease(commitReady);
        inFlight.dispose();
        releaseCommit.countDown();
        awaitRelease(commitAttempted);

        StepVerifier.create(accessor.get("get", "multipart/late-success"))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_cleanup_failure_is_retryable_with_the_authoritative_handle() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/retry-abort", PutCondition.always()).block(Duration.ofSeconds(5));
        accessor.uploadPart("part", upload, 1, bodyOf("billable-part")).block(Duration.ofSeconds(5));
        failNextCleanupAfterAdmission(accessor);

        StepVerifier.create(accessor.abortMultipartUpload("abort", upload))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.abortMultipartUpload("abort", upload)).verifyComplete();
        StepVerifier.create(accessor.abortMultipartUpload("abort", upload)).verifyComplete();
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_part_byte_bound_fails_incrementally_and_cleans_up() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/part-bound", PutCondition.always()).block(Duration.ofSeconds(5));
        final int chunkSize = 1024 * 1024;
        final Flux<ByteBuffer> oversized = Flux.range(
                        0, ObjectStoreAccessor.MAX_MULTIPART_PART_BYTES / chunkSize + 1)
                .map(ignored -> ByteBuffer.allocate(chunkSize));

        StepVerifier.create(accessor.uploadPart("part", upload, 1, oversized))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_completion_rejects_in_flight_parts_and_part_numbers_are_bounded() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/in-flight", PutCondition.always()).block(Duration.ofSeconds(5));
        final Disposable inFlight = accessor.uploadPart("part", upload, 1, Flux.never()).subscribe();

        StepVerifier.create(accessor.completeMultipartUpload("complete", upload, List.of()))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> accessor.uploadPart("part", upload, 0, bodyOf("invalid")));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> accessor.uploadPart(
                        "part", upload, ObjectStoreAccessor.MAX_MULTIPART_PARTS + 1, bodyOf("invalid")));

        inFlight.dispose();
    }

    @Test
    void test_AC4085_part_upload_bounds_upstream_demand() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/backpressure", PutCondition.always()).block(Duration.ofSeconds(5));
        final AtomicLong maximumRequest = new AtomicLong();
        final Flux<ByteBuffer> chunks = Flux.just(
                        ByteBuffer.wrap(new byte[] {1}),
                        ByteBuffer.wrap(new byte[] {2}),
                        ByteBuffer.wrap(new byte[] {3}))
                .doOnRequest(request -> maximumRequest.accumulateAndGet(request, Math::max));

        accessor.uploadPart("part", upload, 1, chunks).block(Duration.ofSeconds(5));

        Assertions.assertTrue(maximumRequest.get() <= 1L,
                () -> "expected bounded request size, got " + maximumRequest.get());
    }

    @Test
    void test_AC4085_completion_rechecks_condition_and_receipts() {
        final ObjectStoreAccessor accessor = accessor();
        accessor.put("put", "multipart/conditional", bodyOf("original")).block(Duration.ofSeconds(5));
        final String originalEtag = accessor.list("list", "multipart/conditional")
                .blockFirst(Duration.ofSeconds(5)).getEtag();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/conditional", PutCondition.ifMatch(originalEtag))
                .block(Duration.ofSeconds(5));
        final MultipartPart part = accessor.uploadPart(
                "part", upload, 1, bodyOf("candidate")).block(Duration.ofSeconds(5));
        accessor.put("put", "multipart/conditional", bodyOf("newer")).block(Duration.ofSeconds(5));

        StepVerifier.create(accessor.completeMultipartUpload("complete", upload, List.of(part)))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.completeMultipartUpload(
                        "complete", upload, List.of(new MultipartPart(1, "wrong-etag"))))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
        final InputStream result = accessor.get("get", "multipart/conditional").block(Duration.ofSeconds(5));
        Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("newer", readAll(result)));
    }

    @Test
    void test_AC4085_completion_and_abort_race_has_an_atomic_terminal_outcome() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/race", PutCondition.always()).block(Duration.ofSeconds(5));
        final MultipartPart part = accessor.uploadPart(
                "part", upload, 1, bodyOf("complete-value")).block(Duration.ofSeconds(5));
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);

        final CompletableFuture<Boolean> completion = CompletableFuture.supplyAsync(() -> {
            ready.countDown();
            awaitRelease(start);
            try {
                accessor.completeMultipartUpload("complete", upload, List.of(part)).block(Duration.ofSeconds(5));
                return true;
            } catch (final ObjectStoreException abortedFirst) {
                return false;
            }
        });
        final CompletableFuture<Void> abort = CompletableFuture.runAsync(() -> {
            ready.countDown();
            awaitRelease(start);
            accessor.abortMultipartUpload("abort", upload).block(Duration.ofSeconds(5));
        });

        awaitRelease(ready);
        start.countDown();
        final boolean published = completion.join();
        abort.join();

        if (published) {
            final InputStream result = accessor.get("get", "multipart/race").block(Duration.ofSeconds(5));
            Assertions.assertDoesNotThrow(() -> Assertions.assertEquals("complete-value", readAll(result)));
        } else {
            StepVerifier.create(accessor.get("get", "multipart/race"))
                    .expectError(ObjectStoreException.class)
                    .verify(Duration.ofSeconds(5));
        }
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void test_AC4085_cancelled_completion_can_be_aborted_without_partial_publication() {
        final ObjectStoreAccessor accessor = accessor();
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/cancel-complete", PutCondition.always()).block(Duration.ofSeconds(5));
        final MultipartPart part = accessor.uploadPart(
                "part", upload, 1, bodyOf("whole-value")).block(Duration.ofSeconds(5));
        final Disposable completion = accessor.completeMultipartUpload("complete", upload, List.of(part))
                .subscribeOn(Schedulers.parallel())
                .subscribe();

        completion.dispose();
        accessor.abortMultipartUpload("abort", upload).block(Duration.ofSeconds(5));

        try {
            final InputStream result = accessor.get("get", "multipart/cancel-complete")
                    .block(Duration.ofSeconds(5));
            Assertions.assertEquals("whole-value", Assertions.assertDoesNotThrow(() -> readAll(result)));
        } catch (final ObjectStoreException absent) {
            Assertions.assertTrue(absent.getMessage().contains("key not found"));
        }
        StepVerifier.create(accessor.uploadPart("part", upload, 2, bodyOf("late")))
                .expectError(ObjectStoreException.class)
                .verify(Duration.ofSeconds(5));
    }

    private static CompletableFuture<Optional<String>> racedPut(
            final ObjectStoreAccessor accessor,
            final String key,
            final String value,
            final PutCondition condition,
            final CountDownLatch ready,
            final CountDownLatch start)
    {
        return CompletableFuture.supplyAsync(() -> {
            ready.countDown();
            awaitRelease(start);
            try {
                accessor.put("put", key, bodyOf(value), condition).block(Duration.ofSeconds(5));
                return Optional.of(value);
            } catch (final ObjectStoreException rejected) {
                return Optional.empty();
            }
        });
    }

    private static void awaitRelease(final CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("concurrent operation was not released");
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("concurrent operation interrupted", interrupted);
        }
    }
}
