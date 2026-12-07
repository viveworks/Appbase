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

package com.viveworks.appbase.security.kms;

import java.util.Objects;
import java.util.Optional;

/** A sanitized provider-neutral KMS failure. */
public final class KmsException extends RuntimeException {
    private final KmsErrorCode code;
    private final String correlationId;

    /** Creates a stable failure containing only caller-safe text. */
    public KmsException(final KmsErrorCode code, final String safeMessage, final String correlationId) {
        super(Objects.requireNonNull(safeMessage, "safeMessage"));
        this.code = Objects.requireNonNull(code, "code");
        this.correlationId = correlationId;
    }

    /** Creates an invalid-request failure. */
    public static KmsException invalidRequest(final String safeMessage) {
        return new KmsException(KmsErrorCode.INVALID_REQUEST, safeMessage, null);
    }

    /** Creates a sanitized authenticated-envelope integrity failure. */
    public static KmsException integrityFailure(final String safeMessage) {
        return new KmsException(KmsErrorCode.INTEGRITY_FAILURE, safeMessage, null);
    }

    /**
     * Creates a provider failure while intentionally discarding unsafe provider detail.
     */
    public static KmsException providerFailure(final String safeMessage,
                                               final String unsafeProviderDetail,
                                               final String correlationId) {
        Objects.requireNonNull(unsafeProviderDetail, "unsafeProviderDetail");
        return new KmsException(KmsErrorCode.PROVIDER_FAILURE, safeMessage, correlationId);
    }

    /** Returns the stable error category. */
    public KmsErrorCode code() {
        return code;
    }

    /** Returns non-sensitive correlation metadata when available. */
    public Optional<String> correlationId() {
        return Optional.ofNullable(correlationId);
    }
}
