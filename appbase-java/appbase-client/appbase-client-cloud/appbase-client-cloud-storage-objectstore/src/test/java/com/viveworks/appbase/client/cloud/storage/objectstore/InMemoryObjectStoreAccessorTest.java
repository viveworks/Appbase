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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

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
}
