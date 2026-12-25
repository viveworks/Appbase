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
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreException;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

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
