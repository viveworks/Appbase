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

/**
 * Stable, sanitized reasons emitted by the shared JWKS verifier.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum JwksVerificationFailureReason {
    /**
 * The bearer is not a signed JWT.
 */
    MALFORMED,
    /**
 * Signature verification failed.
 */
    INVALID_SIGNATURE,
    /**
 * The issuer does not match policy.
 */
    INVALID_ISSUER,
    /**
 * The audience does not match policy.
 */
    INVALID_AUDIENCE,
    /**
 * The declared signing algorithm is not allowlisted.
 */
    DISALLOWED_ALGORITHM,
    /**
 * The provider token-type claim does not match policy.
 */
    INVALID_TOKEN_TYPE,
    /**
 * No usable verification key could be obtained.
 */
    KEY_UNAVAILABLE,
    /**
 * The token is not valid yet.
 */
    TOKEN_NOT_YET_VALID,
    /**
 * The token expired or exceeded its maximum age.
 */
    TOKEN_EXPIRED,
    /**
 * A required claim is absent or malformed.
 */
    CLAIM_REJECTED
}
