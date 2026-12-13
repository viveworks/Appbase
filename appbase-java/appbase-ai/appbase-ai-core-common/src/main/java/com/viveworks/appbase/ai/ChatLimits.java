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

package com.viveworks.appbase.ai;

import java.util.LinkedHashMap;
import java.util.Map;

/** Internal validation shared by the immutable public models. */
final class ChatLimits {

    static final int MAX_IDENTIFIER_LENGTH = 128;
    static final int MAX_CONTENT_LENGTH = 65_536;
    static final int MAX_MESSAGES = 128;
    static final int MAX_METADATA_ENTRIES = 64;
    static final int MAX_METADATA_VALUE_LENGTH = 4_096;
    static final int MAX_ERROR_MESSAGE_LENGTH = 1_024;

    private ChatLimits() {
    }

    static String requireIdentifier(final String value, final String field) {
        if (value == null || value.isBlank() || value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new ChatValidationException(field + " must contain 1 to " +
                    MAX_IDENTIFIER_LENGTH + " non-blank characters");
        }
        return value;
    }

    static String requireContent(final String value, final String field, final boolean allowEmpty) {
        if (value == null || (!allowEmpty && value.isBlank()) || value.length() > MAX_CONTENT_LENGTH) {
            throw new ChatValidationException(field + " exceeds its allowed content bounds");
        }
        return value;
    }

    static String requireErrorMessage(final String value) {
        if (value == null || value.isBlank() || value.length() > MAX_ERROR_MESSAGE_LENGTH) {
            throw new ChatValidationException("message must contain 1 to " +
                    MAX_ERROR_MESSAGE_LENGTH + " non-blank characters");
        }
        return value;
    }

    static Map<String, String> copyMetadata(final Map<String, String> metadata) {
        if (metadata == null) {
            throw new ChatValidationException("metadata must not be null");
        }
        if (metadata.size() > MAX_METADATA_ENTRIES) {
            throw new ChatValidationException("metadata has too many entries");
        }
        final Map<String, String> copy = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            final String safeKey = requireIdentifier(key, "metadata key");
            if (value == null || value.length() > MAX_METADATA_VALUE_LENGTH) {
                throw new ChatValidationException("metadata value exceeds its allowed bounds");
            }
            copy.put(safeKey, value);
        });
        return Map.copyOf(copy);
    }
}
