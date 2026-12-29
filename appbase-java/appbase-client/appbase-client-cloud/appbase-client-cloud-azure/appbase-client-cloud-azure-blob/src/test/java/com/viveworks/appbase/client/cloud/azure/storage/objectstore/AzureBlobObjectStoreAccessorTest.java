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

import com.azure.core.http.rest.PagedFlux;
import com.azure.core.http.rest.PagedResponse;
import com.azure.core.http.rest.Response;
import com.azure.storage.blob.BlobAsyncClient;
import com.azure.storage.blob.BlobContainerAsyncClient;
import com.azure.storage.blob.models.BlobDownloadAsyncResponse;
import com.azure.storage.blob.models.BlobItem;
import com.azure.storage.blob.models.BlobItemProperties;
import com.azure.storage.blob.models.BlobProperties;
import com.azure.storage.blob.models.BlobRange;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlockBlobItem;
import com.azure.storage.blob.models.ListBlobsOptions;
import com.azure.storage.blob.models.ParallelTransferOptions;
import com.viveworks.appbase.client.cloud.storage.objectstore.ByteRange;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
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
import static org.mockito.Mockito.when;

/**
 * Focused SDK-boundary tests for the Azure Blob object-store leaf.
 */
@ExtendWith(MockitoExtension.class)
class AzureBlobObjectStoreAccessorTest {

    private static final OffsetDateTime UPDATED = OffsetDateTime.of(
            2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);

    @Mock
    private BlobContainerAsyncClient container;
    @Mock
    private BlobAsyncClient blob;
    @Mock
    private Response<BlockBlobItem> uploadResponse;

    private AzureBlobObjectStoreAccessor accessor;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient()
                .when(container.getBlobAsyncClient(any(String.class)))
                .thenReturn(blob);
        accessor = new AzureBlobObjectStoreAccessor(container);
    }

    @Test
    @SuppressWarnings("unchecked")
    void streamsPutAndMapsExactRequestConditions() {
        final ArgumentCaptor<Flux<ByteBuffer>> content = ArgumentCaptor.forClass(Flux.class);
        final ArgumentCaptor<BlobRequestConditions> conditions =
                ArgumentCaptor.forClass(BlobRequestConditions.class);
        when(blob.uploadWithResponse(
                content.capture(),
                any(ParallelTransferOptions.class),
                eq(null),
                eq(null),
                eq(null),
                conditions.capture())).thenReturn(Mono.just(uploadResponse));

        StepVerifier.create(accessor.put(
                        "create",
                        "key",
                        Flux.just(ByteBuffer.wrap("azure".getBytes(StandardCharsets.UTF_8))),
                        PutCondition.ifAbsent()))
                .verifyComplete();

        Assertions.assertEquals("*", conditions.getValue().getIfNoneMatch());
        Assertions.assertArrayEquals(
                "azure".getBytes(StandardCharsets.UTF_8),
                collect(content.getValue()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void mapsIfMatchWithoutReadingTheObjectFirst() {
        final ArgumentCaptor<BlobRequestConditions> conditions =
                ArgumentCaptor.forClass(BlobRequestConditions.class);
        when(blob.uploadWithResponse(
                any(Flux.class),
                any(ParallelTransferOptions.class),
                eq(null),
                eq(null),
                eq(null),
                conditions.capture())).thenReturn(Mono.just(uploadResponse));

        StepVerifier.create(accessor.put(
                        "replace",
                        "key",
                        Flux.just(ByteBuffer.wrap(new byte[] {1})),
                        PutCondition.ifMatch("etag")))
                .verifyComplete();

        Assertions.assertEquals("etag", conditions.getValue().getIfMatch());
    }

    @Test
    void opensFullAndRangedStreamingReads() throws Exception {
        when(blob.downloadStream()).thenReturn(Flux.just(
                ByteBuffer.wrap("full".getBytes(StandardCharsets.UTF_8))));
        final BlobProperties properties = org.mockito.Mockito.mock(BlobProperties.class);
        final BlobDownloadAsyncResponse download = org.mockito.Mockito.mock(
                BlobDownloadAsyncResponse.class);
        when(properties.getBlobSize()).thenReturn(10L);
        when(blob.getProperties()).thenReturn(Mono.just(properties));
        when(blob.downloadStreamWithResponse(
                any(BlobRange.class), eq(null), eq(null), eq(false)))
                .thenReturn(Mono.just(download));
        when(download.getValue()).thenReturn(Flux.just(
                ByteBuffer.wrap("range".getBytes(StandardCharsets.UTF_8))));

        try (InputStream full = accessor.get("get", "key").block();
             InputStream ranged = accessor.get("range", "key", ByteRange.of(2, 6)).block())
        {
            Assertions.assertNotNull(full);
            Assertions.assertNotNull(ranged);
            Assertions.assertEquals("full", new String(full.readAllBytes(), StandardCharsets.UTF_8));
            Assertions.assertEquals(
                    "range", new String(ranged.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void rejectsOutOfBoundsRangeBeforeDownload() {
        final BlobProperties properties = org.mockito.Mockito.mock(BlobProperties.class);
        when(properties.getBlobSize()).thenReturn(4L);
        when(blob.getProperties()).thenReturn(Mono.just(properties));

        StepVerifier.create(accessor.get("range", "key", ByteRange.from(4)))
                .expectError(ObjectStoreException.class)
                .verify();
    }

    @Test
    @SuppressWarnings("unchecked")
    void mapsNativeMetadataAndOpaqueContinuationToken() {
        final BlobItemProperties properties = new BlobItemProperties()
                .setContentLength(3L)
                .setETag("etag")
                .setLastModified(UPDATED);
        final BlobItem item = new BlobItem()
                .setName("prefix/key")
                .setVersionId("version")
                .setProperties(properties);
        final PagedResponse<BlobItem> page = org.mockito.Mockito.mock(PagedResponse.class);
        when(page.getValue()).thenReturn(List.of(item));
        when(page.getContinuationToken()).thenReturn("next-token");
        when(container.listBlobs(any(ListBlobsOptions.class), eq(null)))
                .thenReturn(new PagedFlux<>(() -> Mono.just(page)));

        final ListPage result = accessor.listPage(
                "list", "prefix/", Optional.empty(), 1).block();

        Assertions.assertNotNull(result);
        Assertions.assertEquals("prefix/key", result.getBlobs().get(0).getKey());
        Assertions.assertEquals(Optional.of("version"), result.getBlobs().get(0).getVersionId());
        Assertions.assertEquals("next-token", result.getNextCursor().orElseThrow().getToken());
    }

    @Test
    @SuppressWarnings("unchecked")
    void completesBufferedMultipartThroughOneConditionalAtomicUpload() {
        final ArgumentCaptor<Flux<ByteBuffer>> content = ArgumentCaptor.forClass(Flux.class);
        final ArgumentCaptor<BlobRequestConditions> conditions =
                ArgumentCaptor.forClass(BlobRequestConditions.class);
        when(blob.uploadWithResponse(
                content.capture(),
                any(ParallelTransferOptions.class),
                eq(null),
                eq(null),
                eq(null),
                conditions.capture())).thenReturn(Mono.just(uploadResponse));
        final byte[] first = new byte[ObjectStoreAccessor.MIN_MULTIPART_NON_FINAL_PART_BYTES];
        java.util.Arrays.fill(first, (byte) 'a');
        final byte[] last = "last".getBytes(StandardCharsets.UTF_8);
        final MultipartUpload upload = accessor.beginMultipartUpload(
                "begin", "multipart", PutCondition.ifAbsent()).block();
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

        final byte[] uploaded = collect(content.getValue());
        Assertions.assertEquals(first.length + last.length, uploaded.length);
        Assertions.assertArrayEquals(
                last, java.util.Arrays.copyOfRange(uploaded, first.length, uploaded.length));
        Assertions.assertEquals("*", conditions.getValue().getIfNoneMatch());
    }

    @Test
    void abortCancelsAndDrainsActivePartsWithoutTouchingAzure() {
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
        verify(container, org.mockito.Mockito.never()).getBlobAsyncClient(any(String.class));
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
        Assertions.assertTrue(maximumRequest.get() <= 1L);
    }

    @Test
    void validatesAndRedactsNonSecretConfiguration() {
        final AzureBlobObjectStoreConfiguration configuration =
                new AzureBlobObjectStoreConfiguration(
                        URI.create("https://account.blob.core.windows.net"),
                        "account",
                        "container");
        Assertions.assertEquals("account", configuration.getAccountName());
        Assertions.assertEquals("container", configuration.getContainer());
        Assertions.assertFalse(configuration.toString().contains("token"));
        Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> new AzureBlobObjectStoreConfiguration(
                        URI.create("https://user@account.blob.core.windows.net"),
                        "account",
                        "container"));
    }

    private static byte[] collect(final Flux<ByteBuffer> source) {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        source.toIterable().forEach(buffer -> {
            final ByteBuffer copy = buffer.asReadOnlyBuffer();
            final byte[] bytes = new byte[copy.remaining()];
            copy.get(bytes);
            output.writeBytes(bytes);
        });
        return output.toByteArray();
    }
}
