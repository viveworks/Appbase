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

package com.viveworks.appbase.client.cloud.core.retry;

/**
 * What a cloud operation failure means for retrying it. Does not exist anywhere else in
 * Appbase today -- {@code ReactiveOperationConfiguration}/{@code AbstractReactiveAccessor}'s
 * existing retry spine (every other reactive client module, including the current
 * {@code appbase-client-cloud-aws-s3} leaf, already uses it for deadlines/cancellation/backoff)
 * retries every error the same blind way up to its configured attempt count, with no concept of
 * "this one will never succeed no matter how many times we retry it." Cloud SDK errors need
 * that distinction (a throttling response should back off and retry; a permissions failure
 * retried five times just burns five calls finding out it is still a permissions failure), so
 * N01 defines it once here rather than each leaf inventing its own.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum CloudRetryClassification {
    /** A transient condition (timeout, connection reset, 5xx) -- retry with backoff. */
    RETRYABLE_TRANSIENT,
    /** The provider explicitly asked the caller to slow down -- retry with (larger) backoff. */
    RETRYABLE_THROTTLED,
    /** Retrying cannot succeed (bad request, permissions, not-found, ...) -- never retry. */
    NON_RETRYABLE,
    /** No classifier recognized this failure shape. Treated as non-retryable: fail closed, never guess retryable. */
    UNKNOWN
}
