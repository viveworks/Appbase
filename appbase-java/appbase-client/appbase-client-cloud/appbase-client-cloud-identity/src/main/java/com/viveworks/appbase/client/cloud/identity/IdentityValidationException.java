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

package com.viveworks.appbase.client.cloud.identity;

import java.util.Objects;

/**
 * Sanitized identity validation failure. Its message is derived only from a stable reason and
 * never from a bearer, claim value, provider message, issuer, audience, key id, or tenant id.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class IdentityValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final IdentityValidationFailureReason reason;

    private IdentityValidationException(final IdentityValidationFailureReason reason) {
        super("Identity validation failed: " + reason.name());
        this.reason = reason;
    }

    public static IdentityValidationException forReason(final IdentityValidationFailureReason reason) {
        return new IdentityValidationException(Objects.requireNonNull(reason, "reason"));
    }

    public IdentityValidationFailureReason getReason() {
        return reason;
    }
}
