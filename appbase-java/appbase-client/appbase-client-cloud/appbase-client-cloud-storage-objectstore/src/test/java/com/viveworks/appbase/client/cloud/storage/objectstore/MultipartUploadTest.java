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
class MultipartUploadTest {

    @Test
    void test_AC4085_upload_handle_is_validated_and_redacted() {
        final MultipartUpload upload = MultipartUpload.of("secret-provider-token", "customer/key");

        Assertions.assertEquals("secret-provider-token", upload.getUploadId());
        Assertions.assertEquals("customer/key", upload.getKey());
        Assertions.assertFalse(upload.toString().contains("secret-provider-token"));
        Assertions.assertFalse(upload.toString().contains("customer/key"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> MultipartUpload.of(" ", "key"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> MultipartUpload.of("id", "bad\nkey"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> MultipartUpload.of("unsafe" + (char) 0x202e, "key"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> MultipartUpload.of("x".repeat(MultipartUpload.MAX_UPLOAD_ID_LENGTH + 1), "key"));
    }
}
