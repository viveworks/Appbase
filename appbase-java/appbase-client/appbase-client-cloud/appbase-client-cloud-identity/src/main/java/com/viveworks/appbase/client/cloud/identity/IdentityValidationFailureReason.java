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

/**
 * Stable, provider-neutral reasons for fail-closed identity validation.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum IdentityValidationFailureReason {
    /** The bearer is unknown to the selected validator. */
    UNKNOWN_TOKEN,
    /** The bearer signature is invalid. */
    INVALID_SIGNATURE,
    /** The issuer does not exactly match policy. */
    INVALID_ISSUER,
    /** The audience does not exactly match policy. */
    INVALID_AUDIENCE,
    /** The signing algorithm is not allowlisted. */
    DISALLOWED_ALGORITHM,
    /** The token type does not exactly match policy. */
    INVALID_TOKEN_TYPE,
    /** The referenced verification key is unavailable. */
    KEY_UNAVAILABLE,
    /** The token is not valid yet. */
    TOKEN_NOT_YET_VALID,
    /** The token is expired or older than policy permits. */
    TOKEN_EXPIRED,
    /** A claim violates the allowlist or its bounded shape. */
    CLAIM_REJECTED,
    /** Tenant or connection context does not match policy. */
    POLICY_MISMATCH
}
