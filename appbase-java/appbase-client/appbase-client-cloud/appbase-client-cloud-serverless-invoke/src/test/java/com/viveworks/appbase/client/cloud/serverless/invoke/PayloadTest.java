/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/navaneeth-mysore/Appbase).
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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import com.viveworks.appbase.core.AppbaseRuntimeException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayloadTest {

    private static final byte[] BODY = "hello".getBytes(StandardCharsets.UTF_8);

    @Test
    void construct_withinBound_succeeds() {
        final Payload payload = new Payload(BODY, Collections.emptyMap(), null);
        assertArrayEquals(BODY, payload.getBody());
        assertTrue(payload.getMetadata().isEmpty());
        assertFalse(payload.getIdempotencyKey().isPresent());
    }

    @Test
    void construct_withIdempotencyKey_isRetained() {
        final Payload payload = new Payload(BODY, Collections.emptyMap(), "req-1");
        assertEquals("req-1", payload.getIdempotencyKey().orElseThrow());
    }

    @Test
    void construct_bodyOverMaxBound_failsClosed() {
        final byte[] tooLarge = new byte[Payload.MAX_BODY_BYTES + 1];
        assertThrows(IllegalArgumentException.class, () -> new Payload(tooLarge, Collections.emptyMap(), null));
    }

    @Test
    void construct_bodyExactlyAtMaxBound_succeeds() {
        final byte[] atBound = new byte[Payload.MAX_BODY_BYTES];
        final Payload payload = new Payload(atBound, Collections.emptyMap(), null);
        assertEquals(Payload.MAX_BODY_BYTES, payload.getBody().length);
    }

    @Test
    void construct_nullBody_failsClosed() {
        assertThrows(AppbaseRuntimeException.class, () -> new Payload(null, Collections.emptyMap(), null));
    }

    @Test
    void construct_metadataKeyWithDisallowedCharacters_failsClosed() {
        final Map<String, String> metadata = Collections.singletonMap("content type", "text/plain");
        assertThrows(IllegalArgumentException.class, () -> new Payload(BODY, metadata, null));
    }

    @Test
    void construct_metadataValueOverMaxLength_failsClosed() {
        final Map<String, String> metadata =
                Collections.singletonMap("content-type", "x".repeat(Payload.MAX_METADATA_VALUE_LENGTH + 1));
        assertThrows(IllegalArgumentException.class, () -> new Payload(BODY, metadata, null));
    }

    @Test
    void construct_metadataValueContainingSlash_isAccepted() {
        final Map<String, String> metadata = Collections.singletonMap("content-type", "application/json");
        final Payload payload = new Payload(BODY, metadata, null);
        assertEquals("application/json", payload.getMetadata().get("content-type"));
    }

    @Test
    void getBody_returnsDefensiveCopy_mutatingItDoesNotAffectThePayload() {
        final Payload payload = new Payload(BODY, Collections.emptyMap(), null);
        final byte[] firstRead = payload.getBody();
        firstRead[0] = (byte) 0;
        assertArrayEquals(BODY, payload.getBody());
    }

    @Test
    void construct_mutatingTheOriginalBodyArrayAfterConstruction_doesNotAffectThePayload() {
        final byte[] mutableBody = BODY.clone();
        final Payload payload = new Payload(mutableBody, Collections.emptyMap(), null);
        mutableBody[0] = (byte) 0;
        assertArrayEquals(BODY, payload.getBody());
    }

    @Test
    void toString_neverContainsTheBodyText() {
        assertFalse(new Payload(BODY, Collections.emptyMap(), null).toString().contains("hello"));
    }
}
