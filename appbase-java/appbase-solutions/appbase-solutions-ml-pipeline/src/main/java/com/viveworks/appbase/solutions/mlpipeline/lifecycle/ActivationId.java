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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import java.nio.ByteBuffer;
import java.security.SecureRandom;

public record ActivationId(long mostSignificantBits, long leastSignificantBits) {
    private static final SecureRandom RANDOM = new SecureRandom();

    public static ActivationId random() {
        var bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        var buffer = ByteBuffer.wrap(bytes);
        return new ActivationId(buffer.getLong(), buffer.getLong());
    }

    public static ActivationId fromHex(String hex) {
        if (hex == null || !hex.matches("[0-9a-f]{32}")) {
            throw new IllegalArgumentException("activation ID must be 32 lowercase hexadecimal characters");
        }
        return new ActivationId(Long.parseUnsignedLong(hex.substring(0, 16), 16),
                Long.parseUnsignedLong(hex.substring(16), 16));
    }

    @Override
    public String toString() {
        return "%016x%016x".formatted(mostSignificantBits, leastSignificantBits);
    }
}
