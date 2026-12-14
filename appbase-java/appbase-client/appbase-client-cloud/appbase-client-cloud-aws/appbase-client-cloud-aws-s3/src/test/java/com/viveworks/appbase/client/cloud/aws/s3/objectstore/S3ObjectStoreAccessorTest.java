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

import com.viveworks.appbase.client.cloud.aws.s3.accessor.reactive.ReactiveS3Accessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListCursor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ListPage;
import com.viveworks.appbase.client.cloud.storage.objectstore.PutCondition;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.core.async.AsyncRequestBody;
import software.amazon.awssdk.services.s3.S3AsyncClient;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@ExtendWith(MockitoExtension.class)
class S3ObjectStoreAccessorTest {

    @Mock
    private ReactiveS3Accessor delegate;

    @Mock
    private S3AsyncClient client;

    private S3ObjectStoreAccessor accessor;

    @BeforeEach
    void setUp() {
        accessor = new S3ObjectStoreAccessor(delegate, "contract-bucket");
        Mockito.doAnswer(invocation -> {
            final Function<S3AsyncClient, CompletableFuture<?>> command = invocation.getArgument(1);
            return Mono.fromFuture(command.apply(client));
        }).when(delegate).command(Mockito.anyString(), Mockito.any());
    }

    @Test
    void test_AC4085_conditionalPutUsesTheNativeS3HeaderAndStreamingBody() {
        Mockito.when(client.putObject(Mockito.any(PutObjectRequest.class), Mockito.any(AsyncRequestBody.class)))
                .thenReturn(CompletableFuture.completedFuture(PutObjectResponse.builder().build()));

        accessor.put(
                        "put",
                        "tenant/object",
                        Flux.just(ByteBuffer.wrap(new byte[] {1, 2, 3})),
                        PutCondition.ifAbsent())
                .block();

        final ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        Mockito.verify(client).putObject(request.capture(), Mockito.any(AsyncRequestBody.class));
        Assertions.assertEquals("contract-bucket", request.getValue().bucket());
        Assertions.assertEquals("tenant/object", request.getValue().key());
        Assertions.assertEquals(
                "*",
                request.getValue().overrideConfiguration().orElseThrow()
                        .headers().get("If-None-Match").get(0));
    }

    @Test
    void test_AC4085_listPageUsesAndReturnsNativeContinuationTokens() {
        final S3Object item = S3Object.builder()
                .key("tenant/object")
                .size(3L)
                .eTag("etag")
                .lastModified(Instant.EPOCH)
                .build();
        Mockito.when(client.listObjectsV2(Mockito.any(ListObjectsV2Request.class)))
                .thenReturn(CompletableFuture.completedFuture(ListObjectsV2Response.builder()
                        .contents(item)
                        .nextContinuationToken("next-token")
                        .build()));

        final ListPage page = accessor.listPage(
                        "list", "tenant/", Optional.of(ListCursor.of("current-token")), 25)
                .block();

        final ArgumentCaptor<ListObjectsV2Request> request = ArgumentCaptor.forClass(ListObjectsV2Request.class);
        Mockito.verify(client).listObjectsV2(request.capture());
        Assertions.assertEquals("current-token", request.getValue().continuationToken());
        Assertions.assertEquals(25, request.getValue().maxKeys());
        Assertions.assertEquals("tenant/object", page.getBlobs().get(0).getKey());
        Assertions.assertEquals("next-token", page.getNextCursor().orElseThrow().getToken());
    }
}
