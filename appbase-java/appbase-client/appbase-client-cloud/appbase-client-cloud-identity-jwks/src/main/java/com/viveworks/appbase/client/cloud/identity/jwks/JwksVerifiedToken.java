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

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verified JWT data returned only after signature and policy validation.
 *
 * @author Navaneeth Mysore G
 * @param subject verified subject
 * @param issuer verified issuer
 * @param audience verified audience values
 * @param expiresAt verified expiry
 * @param claims cryptographically verified claim set
 * @since 2.0.0
 */
public record JwksVerifiedToken(
        String subject,
        String issuer,
        List<String> audience,
        Instant expiresAt,
        Map<String, Object> claims)
{

    /**
 * Creates an immutable verified-token result.
 */
    public JwksVerifiedToken(
            final String subject,
            final String issuer,
            final List<String> audience,
            final Instant expiresAt,
            final Map<String, Object> claims)
    {
        this.subject = subject;
        this.issuer = issuer;
        this.audience = List.copyOf(audience);
        this.expiresAt = expiresAt;
        this.claims = Collections.unmodifiableMap(new LinkedHashMap<>(claims));
    }
}
