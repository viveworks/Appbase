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

package com.viveworks.appbase.client.cloud.identity.jwks;

import java.util.Objects;

/**
 * A failure whose message contains only a stable reason.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class JwksVerificationException extends RuntimeException {

    private static final long serialVersionUID = 1L;
    private final JwksVerificationFailureReason reason;

    private JwksVerificationException(final JwksVerificationFailureReason reason) {
        super("JWKS verification failed: " + reason.name());
        this.reason = reason;
    }

    /**
     * Creates a sanitized failure for the supplied stable reason.
     *
     * @param reason stable reason
     * @return sanitized exception
     */
    public static JwksVerificationException forReason(final JwksVerificationFailureReason reason) {
        return new JwksVerificationException(Objects.requireNonNull(reason, "reason"));
    }

    /**
     * Returns the stable failure reason.
     *
     * @return stable reason
     */
    public JwksVerificationFailureReason getReason() {
        return reason;
    }
}
