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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Compile-time and behavioral control for an implementation of the SPI as it existed before
 * conditional put and paginated list were added. If either new method becomes abstract, the
 * legacy implementation below stops compiling.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class ObjectStoreAccessorCompatibilityTest {

    @Test
    void unconditionalPutDefaultDelegatesToTheLegacyMethod() {
        final LegacyAccessor legacy = new LegacyAccessor();

        StepVerifier.create(legacy.put(
                        "put", "key", Flux.just(ByteBuffer.allocate(0)), PutCondition.always()))
                .expectComplete()
                .verify(Duration.ofSeconds(5));

        Assertions.assertTrue(legacy.oldPutCalled.get());
    }

    @Test
    void unsupportedConditionalPutFailsWithoutBreakingTheLegacyImplementation() {
        final LegacyAccessor legacy = new LegacyAccessor();

        StepVerifier.create(legacy.put(
                        "put", "key", Flux.just(ByteBuffer.allocate(0)), PutCondition.ifAbsent()))
                .expectError(UnsupportedOperationException.class)
                .verify(Duration.ofSeconds(5));

        Assertions.assertFalse(legacy.oldPutCalled.get());
    }

    @Test
    void paginatedListDefaultAdaptsTheLegacyListMethod() {
        final LegacyAccessor legacy = new LegacyAccessor();
        final ListPage first = legacy.listPage("list", "prefix/", Optional.empty(), 2)
                .block(Duration.ofSeconds(5));
        Assertions.assertNotNull(first);
        Assertions.assertEquals(List.of("prefix/a", "prefix/b"), keys(first));
        Assertions.assertTrue(first.getNextCursor().isPresent());

        final ListPage second = legacy.listPage("list", "prefix/", first.getNextCursor(), 2)
                .block(Duration.ofSeconds(5));
        Assertions.assertNotNull(second);
        Assertions.assertEquals(List.of("prefix/c"), keys(second));
        Assertions.assertTrue(second.getNextCursor().isEmpty());
    }

    @Test
    void unsupportedMultipartMethodsDoNotBreakTheLegacyImplementation() {
        final LegacyAccessor legacy = new LegacyAccessor();

        StepVerifier.create(legacy.beginMultipartUpload("begin", "key", PutCondition.always()))
                .expectError(UnsupportedOperationException.class)
                .verify(Duration.ofSeconds(5));
    }

    private static List<String> keys(final ListPage page) {
        return page.getBlobs().stream().map(Blob::getKey).collect(Collectors.toList());
    }

    private static final class LegacyAccessor implements ObjectStoreAccessor {

        private final AtomicBoolean oldPutCalled = new AtomicBoolean(false);

        @Override
        public Mono<Void> put(final String op, final String key, final Flux<ByteBuffer> content) {
            return Mono.fromRunnable(() -> oldPutCalled.set(true));
        }

        @Override
        public Mono<InputStream> get(final String op, final String key) {
            return Mono.empty();
        }

        @Override
        public Mono<InputStream> get(final String op, final String key, final ByteRange range) {
            return Mono.empty();
        }

        @Override
        public Flux<Blob> list(final String op, final String prefix) {
            return Flux.just(blob(prefix + "b"), blob(prefix + "a"), blob(prefix + "c"));
        }

        @Override
        public Mono<Void> delete(final String op, final String key) {
            return Mono.empty();
        }

        private static Blob blob(final String key) {
            return new Blob(key, 0, "etag", Optional.empty(), Instant.EPOCH);
        }
    }
}
