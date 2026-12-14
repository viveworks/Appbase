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

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MultipartPartTest {

    @Test
    void test_AC4085_part_receipt_is_bounded_and_redacted() {
        final MultipartPart part = new MultipartPart(1, "secret-provider-completion-token");

        Assertions.assertEquals(1, part.getPartNumber());
        Assertions.assertEquals("secret-provider-completion-token", part.getCompletionToken());
        Assertions.assertFalse(part.toString().contains("secret-provider-completion-token"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new MultipartPart(0, "etag"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new MultipartPart(ObjectStoreAccessor.MAX_MULTIPART_PARTS + 1, "etag"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new MultipartPart(1, " "));
        Assertions.assertThrows(IllegalArgumentException.class, () -> new MultipartPart(1, "bad\netag"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new MultipartPart(1, "unsafe" + (char) 0x202e));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new MultipartPart(1, "x".repeat(MultipartPart.MAX_COMPLETION_TOKEN_LENGTH + 1)));
    }
}
