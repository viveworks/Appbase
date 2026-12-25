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
import com.viveworks.appbase.client.cloud.storage.objectstore.Blob;
import com.viveworks.appbase.client.cloud.storage.objectstore.ByteRange;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListCursor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListPage;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartPart;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartUpload;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreException;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.ListPartsResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Tests the neutral-to-existing-S3 compatibility adapter. */
class S3ObjectStoreAccessorTest {

    @Test
    void streamingPutDelegatesWithoutCollectingThePublisher() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        final Flux<ByteBuffer> content = Flux.just(ByteBuffer.wrap(new byte[] {1, 2, 3}));
        Mockito.when(delegate.writeObject("put", "bucket-a", "path/item", content))
                .thenReturn(Mono.just("path/item"));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        StepVerifier.create(accessor.put("put", "path/item", content)).verifyComplete();

        Mockito.verify(delegate).writeObject("put", "bucket-a", "path/item", content);
    }

    @Test
    void conditionalPutsDispatchToAtomicNativeOperationsWithoutFallback() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        final Flux<ByteBuffer> createContent = Flux.just(ByteBuffer.wrap(new byte[] {1}));
        final Flux<ByteBuffer> replaceContent = Flux.just(ByteBuffer.wrap(new byte[] {2}));
        Mockito.when(delegate.writeObjectIfAbsent(
                        "create", "bucket-a", "path/item", createContent))
                .thenReturn(Mono.just("path/item"));
        Mockito.when(delegate.writeObjectIfMatch(
                        "replace", "bucket-a", "path/item", replaceContent, "etag-1"))
                .thenReturn(Mono.just("path/item"));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        StepVerifier.create(accessor.put(
                        "create", "path/item", createContent, PutCondition.ifAbsent()))
                .verifyComplete();
        StepVerifier.create(accessor.put(
                        "replace", "path/item", replaceContent, PutCondition.ifMatch("etag-1")))
                .verifyComplete();

        Mockito.verify(delegate).writeObjectIfAbsent(
                "create", "bucket-a", "path/item", createContent);
        Mockito.verify(delegate).writeObjectIfMatch(
                "replace", "bucket-a", "path/item", replaceContent, "etag-1");
        Mockito.verifyNoMoreInteractions(delegate);
    }

    @Test
    void conditionalRejectionsMapWithoutLeakingExpectedEtag() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        final Flux<ByteBuffer> content = Flux.just(ByteBuffer.wrap(new byte[] {1}));
        Mockito.when(delegate.writeObjectIfAbsent("create", "bucket-a", "path/item", content))
                .thenReturn(Mono.error(s3Failure(409)));
        Mockito.when(delegate.writeObjectIfMatch(
                        "replace", "bucket-a", "path/item", content, "sensitive-etag"))
                .thenReturn(Mono.error(s3Failure(412)));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        StepVerifier.create(accessor.put(
                        "create", "path/item", content, PutCondition.ifAbsent()))
                .expectErrorSatisfies(S3ObjectStoreAccessorTest::assertSanitizedPrecondition)
                .verify();
        StepVerifier.create(accessor.put(
                        "replace", "path/item", content, PutCondition.ifMatch("sensitive-etag")))
                .expectErrorSatisfies(S3ObjectStoreAccessorTest::assertSanitizedPrecondition)
                .verify();
    }

    @Test
    void fullAndRangedGetMapBytesToInputStreams() throws Exception {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        Mockito.when(delegate.readObjectAsBytes("get", "bucket-a", "path/item"))
                .thenReturn(Mono.just("whole".getBytes(StandardCharsets.UTF_8)));
        Mockito.when(delegate.readObjectRangeAsBytes("get", "bucket-a", "path/item", "bytes=1-3"))
                .thenReturn(Mono.just("hol".getBytes(StandardCharsets.UTF_8)));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        final InputStream whole = accessor.get("get", "path/item").block();
        final InputStream range = accessor.get("get", "path/item", ByteRange.of(1, 3)).block();

        Assertions.assertNotNull(whole);
        Assertions.assertNotNull(range);
        Assertions.assertEquals("whole", new String(whole.readAllBytes(), StandardCharsets.UTF_8));
        Assertions.assertEquals("hol", new String(range.readAllBytes(), StandardCharsets.UTF_8));
    }

    @Test
    void nativeContinuationTokensDriveListAcrossPages() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        final Instant now = Instant.parse("2026-12-24T00:00:00Z");
        final ListObjectsV2Response first = ListObjectsV2Response.builder()
                .contents(s3Object("p/1", 1L, "etag-1", now))
                .nextContinuationToken("native-token")
                .build();
        final ListObjectsV2Response second = ListObjectsV2Response.builder()
                .contents(s3Object("p/2", 2L, "etag-2", now))
                .build();
        Mockito.when(delegate.listObjectsPage("list", "bucket-a", "p/", null, 1000))
                .thenReturn(Mono.just(first));
        Mockito.when(delegate.listObjectsPage("list", "bucket-a", "p/", "native-token", 1000))
                .thenReturn(Mono.just(second));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        StepVerifier.create(accessor.list("list", "p/").map(Blob::getKey))
                .expectNext("p/1", "p/2")
                .verifyComplete();
    }

    @Test
    void listPagePreservesMetadataAndOpaqueCursor() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        final Instant modified = Instant.parse("2026-12-24T00:00:00Z");
        final ListObjectsV2Response response = ListObjectsV2Response.builder()
                .contents(s3Object("p/1", 7L, "etag-1", modified))
                .nextContinuationToken("next-page")
                .build();
        Mockito.when(delegate.listObjectsPage("list", "bucket-a", "p/", "start", 25))
                .thenReturn(Mono.just(response));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        final ListPage page = accessor.listPage(
                "list", "p/", Optional.of(ListCursor.of("start")), 25).block();

        Assertions.assertNotNull(page);
        Assertions.assertEquals(1, page.getBlobs().size());
        Assertions.assertEquals(new Blob("p/1", 7L, "etag-1", Optional.empty(), modified),
                page.getBlobs().get(0));
        Assertions.assertEquals(Optional.of(ListCursor.of("next-page")), page.getNextCursor());
    }

    @Test
    void deleteDelegatesAndProviderNotFoundBecomesNeutral() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        Mockito.when(delegate.deleteObject("delete", "bucket-a", "path/item"))
                .thenReturn(Mono.just(Boolean.TRUE));
        final S3Exception notFound = (S3Exception) S3Exception.builder().statusCode(404).build();
        Mockito.when(delegate.readObjectAsBytes("get", "bucket-a", "missing"))
                .thenReturn(Mono.error(new S3AccessorException(notFound)));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        StepVerifier.create(accessor.delete("delete", "path/item")).verifyComplete();
        StepVerifier.create(accessor.get("get", "missing"))
                .expectErrorMatches(ObjectStoreException.class::isInstance)
                .verify();
    }

    @Test
    @SuppressWarnings("unchecked")
    void multipartUsesNativeReceiptsPortablePartSizingAndConditionalCompletion() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        Mockito.when(delegate.createMultipartUpload("begin", "bucket-a", "multipart/key"))
                .thenReturn(Mono.just("upload-1"));
        Mockito.when(delegate.uploadMultipartPart(
                        Mockito.eq("part"),
                        Mockito.eq("bucket-a"),
                        Mockito.eq("multipart/key"),
                        Mockito.eq("upload-1"),
                        Mockito.anyInt(),
                        Mockito.any()))
                .thenAnswer(invocation -> Flux.from((org.reactivestreams.Publisher<ByteBuffer>)
                                invocation.getArgument(5))
                        .then(Mono.just("etag-" + invocation.getArgument(4))));
        Mockito.when(delegate.completeMultipartUploadIfAbsent(
                        Mockito.eq("complete"),
                        Mockito.eq("bucket-a"),
                        Mockito.eq("multipart/key"),
                        Mockito.eq("upload-1"),
                        Mockito.anyList()))
                .thenReturn(Mono.empty());
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");

        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/key", PutCondition.ifAbsent()).block();
        final MultipartPart first = accessor.uploadPart(
                "part",
                upload,
                1,
                Flux.just(ByteBuffer.wrap(new byte[S3MultipartConfiguration.S3_MIN_NON_FINAL_PART_BYTES])))
                .block();
        final MultipartPart last = accessor.uploadPart(
                "part", upload, 2, Flux.just(ByteBuffer.wrap(new byte[] {1}))).block();

        StepVerifier.create(accessor.completeMultipartUpload(
                        "complete", upload, List.of(first, last)))
                .verifyComplete();

        Mockito.verify(delegate).completeMultipartUploadIfAbsent(
                Mockito.eq("complete"),
                Mockito.eq("bucket-a"),
                Mockito.eq("multipart/key"),
                Mockito.eq("upload-1"),
                Mockito.argThat(parts -> parts.size() == 2 &&
                        parts.get(0).partNumber() == 1 &&
                        "etag-1".equals(parts.get(0).eTag()) &&
                        parts.get(1).partNumber() == 2 &&
                        "etag-2".equals(parts.get(1).eTag())));
    }

    @Test
    @SuppressWarnings("unchecked")
    void configuredNonFinalPartMinimumFailsClosedBeforeCompletionDispatch() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        Mockito.when(delegate.createMultipartUpload("begin", "bucket-a", "multipart/key"))
                .thenReturn(Mono.just("upload-1"));
        Mockito.when(delegate.uploadMultipartPart(
                        Mockito.anyString(),
                        Mockito.anyString(),
                        Mockito.anyString(),
                        Mockito.anyString(),
                        Mockito.anyInt(),
                        Mockito.any()))
                .thenAnswer(invocation -> Flux.from((org.reactivestreams.Publisher<ByteBuffer>)
                                invocation.getArgument(5))
                        .then(Mono.just("etag-" + invocation.getArgument(4))));
        final S3MultipartConfiguration configuration = new S3MultipartConfiguration(
                6 * 1024 * 1024, 2, Duration.ofSeconds(5), Duration.ZERO);
        final S3ObjectStoreAccessor accessor =
                new S3ObjectStoreAccessor(delegate, "bucket-a", configuration);
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/key", PutCondition.always()).block();
        final MultipartPart first = accessor.uploadPart(
                "part", upload, 1, Flux.just(ByteBuffer.wrap(new byte[5 * 1024 * 1024]))).block();
        final MultipartPart last = accessor.uploadPart(
                "part", upload, 2, Flux.just(ByteBuffer.wrap(new byte[] {1}))).block();

        StepVerifier.create(accessor.completeMultipartUpload(
                        "complete", upload, List.of(first, last)))
                .expectError(ObjectStoreException.class)
                .verify();

        Mockito.verify(delegate, Mockito.never()).completeMultipartUpload(
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyList());
    }

    @Test
    void abortRepeatsOnlyWhileListPartsProvesRemotePartsRemain() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        Mockito.when(delegate.createMultipartUpload("begin", "bucket-a", "multipart/key"))
                .thenReturn(Mono.just("upload-1"));
        Mockito.when(delegate.abortMultipartUpload(
                        "abort", "bucket-a", "multipart/key", "upload-1"))
                .thenReturn(Mono.empty());
        final AtomicInteger lists = new AtomicInteger();
        Mockito.when(delegate.listMultipartParts(
                        "abort", "bucket-a", "multipart/key", "upload-1"))
                .thenAnswer(ignored -> lists.getAndIncrement() == 0 ?
                        Mono.just(ListPartsResponse.builder()
                                .parts(software.amazon.awssdk.services.s3.model.Part.builder()
                                        .partNumber(1)
                                        .eTag("etag")
                                        .size(1L)
                                        .build())
                                .build()) :
                        Mono.just(ListPartsResponse.builder().parts(List.of()).build()));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(
                delegate,
                "bucket-a",
                new S3MultipartConfiguration(
                        S3MultipartConfiguration.S3_MIN_NON_FINAL_PART_BYTES,
                        2,
                        Duration.ofSeconds(5),
                        Duration.ZERO));
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/key", PutCondition.always()).block();

        StepVerifier.create(accessor.abortMultipartUpload("abort", upload)).verifyComplete();

        Mockito.verify(delegate, Mockito.times(2)).abortMultipartUpload(
                "abort", "bucket-a", "multipart/key", "upload-1");
        Mockito.verify(delegate, Mockito.times(2)).listMultipartParts(
                "abort", "bucket-a", "multipart/key", "upload-1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void abortCancelsActiveStreamingPartAndWaitsForItsSlotToDrain() {
        final ReactiveS3Accessor delegate = Mockito.mock(ReactiveS3Accessor.class);
        Mockito.when(delegate.createMultipartUpload("begin", "bucket-a", "multipart/key"))
                .thenReturn(Mono.just("upload-1"));
        Mockito.when(delegate.uploadMultipartPart(
                        Mockito.eq("part"),
                        Mockito.eq("bucket-a"),
                        Mockito.eq("multipart/key"),
                        Mockito.eq("upload-1"),
                        Mockito.eq(1),
                        Mockito.any()))
                .thenAnswer(invocation -> Flux.from((org.reactivestreams.Publisher<ByteBuffer>)
                                invocation.getArgument(5))
                        .then(Mono.just("etag-1")));
        Mockito.when(delegate.abortMultipartUpload(
                        "abort", "bucket-a", "multipart/key", "upload-1"))
                .thenReturn(Mono.empty());
        Mockito.when(delegate.listMultipartParts(
                        "abort", "bucket-a", "multipart/key", "upload-1"))
                .thenReturn(Mono.just(ListPartsResponse.builder().parts(List.of()).build()));
        final S3ObjectStoreAccessor accessor = new S3ObjectStoreAccessor(delegate, "bucket-a");
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart/key", PutCondition.always()).block();
        final AtomicBoolean contentSubscribed = new AtomicBoolean();
        final AtomicBoolean contentCancelled = new AtomicBoolean();
        final AtomicBoolean uploadFinalized = new AtomicBoolean();
        final AtomicReference<Throwable> uploadFailure = new AtomicReference<>();
        final Flux<ByteBuffer> streamingContent = Flux
                .just(ByteBuffer.wrap(new byte[] {1}))
                .concatWith(Flux.never())
                .doOnSubscribe(ignored -> contentSubscribed.set(true))
                .doOnCancel(() -> contentCancelled.set(true));

        accessor.uploadPart("part", upload, 1, streamingContent)
                .doFinally(ignored -> uploadFinalized.set(true))
                .subscribe(ignored -> { }, uploadFailure::set);
        Assertions.assertTrue(contentSubscribed.get());

        StepVerifier.create(accessor.abortMultipartUpload("abort", upload)).verifyComplete();

        Assertions.assertTrue(contentCancelled.get());
        Assertions.assertTrue(uploadFinalized.get());
        Assertions.assertInstanceOf(ObjectStoreException.class, uploadFailure.get());
        Mockito.verify(delegate).abortMultipartUpload(
                "abort", "bucket-a", "multipart/key", "upload-1");
        Mockito.verify(delegate).listMultipartParts(
                "abort", "bucket-a", "multipart/key", "upload-1");
    }

    private static S3Object s3Object(
            final String key, final long size, final String etag, final Instant lastModified)
    {
        return S3Object.builder()
                .key(key)
                .size(size)
                .eTag(etag)
                .lastModified(lastModified)
                .build();
    }

    private static S3AccessorException s3Failure(final int statusCode) {
        return new S3AccessorException(S3Exception.builder().statusCode(statusCode).build());
    }

    private static void assertSanitizedPrecondition(final Throwable failure) {
        Assertions.assertInstanceOf(ObjectStoreException.class, failure);
        Assertions.assertTrue(failure.getMessage().contains("precondition not satisfied"));
        Assertions.assertFalse(failure.getMessage().contains("sensitive-etag"));
    }
}
