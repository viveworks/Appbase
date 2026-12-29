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
import com.google.cloud.WriteChannel;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListPage;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartPart;
import com.viveworks.appbase.client.cloud.storage.objectstore.MultipartUpload;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreException;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Focused SDK-boundary tests for the GCS object-store leaf.
 */
@ExtendWith(MockitoExtension.class)
class GcsObjectStoreAccessorTest {

    private static final String BUCKET = "test-bucket";
    private static final OffsetDateTime UPDATED = OffsetDateTime.of(
            2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private Storage storage;
    @Mock
    private WriteChannel writer;

    private GcsObjectStoreAccessor accessor;

    @BeforeEach
    void setUp() {
        accessor = new GcsObjectStoreAccessor(storage, BUCKET, Schedulers.immediate());
    }

    @Test
    void streamsUnconditionalPutThroughTheSdkWriter() throws Exception {
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        when(storage.writer(any(BlobInfo.class), any(Storage.BlobWriteOption[].class)))
                .thenReturn(writer);
        when(writer.write(any(ByteBuffer.class))).thenAnswer(invocation -> {
            final ByteBuffer content = invocation.getArgument(0);
            final int size = content.remaining();
            final byte[] bytes = new byte[size];
            content.get(bytes);
            written.writeBytes(bytes);
            return size;
        });

        StepVerifier.create(accessor.put(
                        "put",
                        "key",
                        Flux.just(ByteBuffer.wrap("gcs".getBytes(StandardCharsets.UTF_8)))))
                .verifyComplete();

        Assertions.assertEquals("gcs", written.toString(StandardCharsets.UTF_8));
        verify(writer).close();
    }

    @Test
    void rejectsMismatchedEtagBeforeOpeningAWriter() {
        final com.google.cloud.storage.Blob current = org.mockito.Mockito.mock(
                com.google.cloud.storage.Blob.class);
        when(storage.get(BlobId.of(BUCKET, "key"))).thenReturn(current);
        when(current.getEtag()).thenReturn("actual");

        StepVerifier.create(accessor.put(
                        "replace",
                        "key",
                        Flux.just(ByteBuffer.wrap(new byte[] {1})),
                        PutCondition.ifMatch("expected")))
                .expectError(ObjectStoreException.class)
                .verify();

        verifyNoInteractions(writer);
    }

    @Test
    void completesBufferedMultipartContentThroughOneSdkWrite() throws Exception {
        final ByteArrayOutputStream written = new ByteArrayOutputStream();
        when(storage.writer(any(BlobInfo.class), any(Storage.BlobWriteOption[].class)))
                .thenReturn(writer);
        when(writer.write(any(ByteBuffer.class))).thenAnswer(invocation -> {
            final ByteBuffer content = invocation.getArgument(0);
            final int size = content.remaining();
            final byte[] bytes = new byte[size];
            content.get(bytes);
            written.writeBytes(bytes);
            return size;
        });
        final byte[] first = new byte[ObjectStoreAccessor.MIN_MULTIPART_NON_FINAL_PART_BYTES];
        java.util.Arrays.fill(first, (byte) 'a');
        final byte[] last = "last".getBytes(StandardCharsets.UTF_8);
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart", PutCondition.always()).block();
        Assertions.assertNotNull(upload);
        final MultipartPart firstReceipt = accessor.uploadPart(
                "first", upload, 1, Flux.just(ByteBuffer.wrap(first))).block();
        final MultipartPart lastReceipt = accessor.uploadPart(
                "last", upload, 2, Flux.just(ByteBuffer.wrap(last))).block();
        Assertions.assertNotNull(firstReceipt);
        Assertions.assertNotNull(lastReceipt);

        StepVerifier.create(accessor.completeMultipartUpload(
                        "complete", upload, List.of(lastReceipt, firstReceipt)))
                .expectError(ObjectStoreException.class)
                .verify();
        StepVerifier.create(accessor.completeMultipartUpload(
                        "complete", upload, List.of(firstReceipt, lastReceipt)))
                .verifyComplete();

        Assertions.assertEquals(first.length + last.length, written.size());
        Assertions.assertEquals('a', written.toByteArray()[0]);
        Assertions.assertArrayEquals(
                last,
                java.util.Arrays.copyOfRange(written.toByteArray(), first.length, written.size()));
        verify(writer).close();
    }

    @Test
    void explicitAbortCancelsAndDrainsActivePartsAndReleasesTheirSlots() {
        final AtomicInteger cancelled = new AtomicInteger();
        final AtomicInteger finalized = new AtomicInteger();
        for (int index = 0; index < ObjectStoreAccessor.MAX_CONCURRENT_MULTIPART_PART_UPLOADS; index++) {
            final MultipartUpload upload = accessor.beginMultipartUpload(
                    "begin", "abort-" + index, PutCondition.always()).block();
            Assertions.assertNotNull(upload);
            accessor.uploadPart(
                            "part",
                            upload,
                            1,
                            Flux.<ByteBuffer>never()
                                    .doOnCancel(cancelled::incrementAndGet)
                                    .doFinally(ignored -> finalized.incrementAndGet()))
                    .subscribe(ignored -> { }, ignored -> { });

            StepVerifier.create(accessor.abortMultipartUpload("abort", upload))
                    .verifyComplete();
        }

        Assertions.assertEquals(
                ObjectStoreAccessor.MAX_CONCURRENT_MULTIPART_PART_UPLOADS, cancelled.get());
        Assertions.assertEquals(
                ObjectStoreAccessor.MAX_CONCURRENT_MULTIPART_PART_UPLOADS, finalized.get());
        assertAnotherPartCanUseTheReleasedSlot("after-abort");
    }

    @Test
    void closeCancelsAndDrainsActivePartsAndReleasesTheirSlots() {
        final AtomicInteger cancelled = new AtomicInteger();
        final AtomicInteger finalized = new AtomicInteger();
        for (int index = 0; index < ObjectStoreAccessor.MAX_CONCURRENT_MULTIPART_PART_UPLOADS; index++) {
            final MultipartUpload upload = accessor.beginMultipartUpload(
                    "begin", "close-" + index, PutCondition.always()).block();
            Assertions.assertNotNull(upload);
            accessor.uploadPart(
                            "part",
                            upload,
                            1,
                            Flux.<ByteBuffer>never()
                                    .doOnCancel(cancelled::incrementAndGet)
                                    .doFinally(ignored -> finalized.incrementAndGet()))
                    .subscribe(ignored -> { }, ignored -> { });
        }

        accessor.close();

        Assertions.assertEquals(
                ObjectStoreAccessor.MAX_CONCURRENT_MULTIPART_PART_UPLOADS, cancelled.get());
        Assertions.assertEquals(
                ObjectStoreAccessor.MAX_CONCURRENT_MULTIPART_PART_UPLOADS, finalized.get());
        assertAnotherPartCanUseTheReleasedSlot("after-close");
    }

    @Test
    void multipartPartRequestsAtMostOneUpstreamBufferAtATime() {
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "bounded-demand", PutCondition.always()).block();
        Assertions.assertNotNull(upload);
        final AtomicLong maximumRequest = new AtomicLong();
        final Flux<ByteBuffer> content = Flux.just(
                        ByteBuffer.wrap(new byte[] {1}),
                        ByteBuffer.wrap(new byte[] {2}),
                        ByteBuffer.wrap(new byte[] {3}))
                .doOnRequest(request -> maximumRequest.accumulateAndGet(request, Math::max));

        final MultipartPart part = accessor.uploadPart("part", upload, 1, content).block();

        Assertions.assertNotNull(part);
        Assertions.assertTrue(
                maximumRequest.get() <= 1L,
                () -> "expected one-at-a-time demand, got " + maximumRequest.get());
    }

    @Test
    @SuppressWarnings("unchecked")
    void mapsNativeMetadataAndOpaquePageToken() {
        final Page<com.google.cloud.storage.Blob> page = org.mockito.Mockito.mock(Page.class);
        final com.google.cloud.storage.Blob blob = org.mockito.Mockito.mock(
                com.google.cloud.storage.Blob.class);
        when(storage.list(eq(BUCKET), any(Storage.BlobListOption[].class))).thenReturn(page);
        when(page.getValues()).thenReturn(List.of(blob));
        when(page.getNextPageToken()).thenReturn("next-token");
        when(blob.getName()).thenReturn("prefix/key");
        when(blob.getSize()).thenReturn(3L);
        when(blob.getEtag()).thenReturn("etag");
        when(blob.getGeneration()).thenReturn(7L);
        when(blob.getUpdateTimeOffsetDateTime()).thenReturn(UPDATED);

        final ListPage result = accessor.listPage(
                "list", "prefix/", Optional.empty(), 1).block();

        Assertions.assertNotNull(result);
        Assertions.assertEquals("prefix/key", result.getBlobs().get(0).getKey());
        Assertions.assertEquals(Optional.of("7"), result.getBlobs().get(0).getVersionId());
        Assertions.assertEquals("next-token", result.getNextCursor().orElseThrow().getToken());
    }

    @Test
    void mapsMissingObjectWithoutOpeningAReader() {
        when(storage.get(BlobId.of(BUCKET, "missing"))).thenReturn(null);

        StepVerifier.create(accessor.get("get", "missing"))
                .expectError(ObjectStoreException.class)
                .verify();
    }

    @Test
    void validatesNonSecretConfiguration() {
        final GcsObjectStoreConfiguration configuration =
                new GcsObjectStoreConfiguration("project", BUCKET);
        Assertions.assertEquals("project", configuration.getProjectId());
        Assertions.assertEquals(BUCKET, configuration.getBucket());
        Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> new GcsObjectStoreConfiguration(" ", BUCKET));
    }

    private void assertAnotherPartCanUseTheReleasedSlot(final String key) {
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", key, PutCondition.always()).block();
        Assertions.assertNotNull(upload);
        final MultipartPart part = accessor.uploadPart(
                "part", upload, 1, Flux.just(ByteBuffer.wrap(new byte[] {1}))).block();
        Assertions.assertNotNull(part);
    }
}
