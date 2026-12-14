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

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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
}
