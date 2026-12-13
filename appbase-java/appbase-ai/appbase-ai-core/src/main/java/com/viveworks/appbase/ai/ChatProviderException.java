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

import java.util.Objects;

/**
 * A provider leaf's own translated failure: authentication, throttling, a malformed response, a
 * timeout, or any other provider-side rejection. Leaves translate their wire-level/SDK-level
 * exceptions into this provider-neutral shape; core and callers never see a provider SDK type.
 *
 * @param providerName a short, stable provider identifier, e.g. {@code "openai"} or {@code "anthropic"}
 * @param code         a provider-neutral failure code, e.g. {@code "AUTH"}, {@code "THROTTLED"},
 *                     {@code "TIMEOUT"}, {@code "MALFORMED_RESPONSE"}
 * @param retryable    whether the same request may reasonably be retried as-is
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class ChatProviderException extends ChatModelException {

    private final String providerName;
    private final String code;
    private final boolean retryable;

    public ChatProviderException(
            final String providerName, final String code, final String message, final boolean retryable) {
        this(providerName, code, message, retryable, null);
    }

    public ChatProviderException(
            final String providerName,
            final String code,
            final String message,
            final boolean retryable,
            final Throwable cause) {
        super(Objects.requireNonNull(providerName, "providerName must not be null") + "/"
                + Objects.requireNonNull(code, "code must not be null") + ": "
                + Objects.requireNonNull(message, "message must not be null"), cause);
        this.providerName = providerName;
        this.code = code;
        this.retryable = retryable;
    }

    public String providerName() {
        return providerName;
    }

    public String code() {
        return code;
    }

    public boolean retryable() {
        return retryable;
    }
}
