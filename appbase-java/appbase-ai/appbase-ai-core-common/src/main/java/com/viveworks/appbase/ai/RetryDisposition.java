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

/**
 * Provider-neutral retry classification for a failed chat operation.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public enum RetryDisposition {
    /** The operation must not be retried. */ NON_RETRYABLE,
    /** Retry may be considered, but the provider supplied no delay. */ RETRYABLE_DELAY_UNKNOWN,
    /** Retry may be considered after the validated delay. */ RETRYABLE_AFTER
}
