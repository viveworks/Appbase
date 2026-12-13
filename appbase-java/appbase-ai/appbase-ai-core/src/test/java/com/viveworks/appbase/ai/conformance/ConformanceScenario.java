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

package com.viveworks.appbase.ai.conformance;

/**
 * One scenario {@link ChatModelConformanceKit} runs against a leaf-supplied {@code ChatModel}. Each
 * leaf's test subclass decides, with its own stub transport, how to make its {@code ChatModel}
 * exhibit the scenario; the kit only asserts the provider-neutral contract that scenario must satisfy.
 */
public enum ConformanceScenario {

    /** A well-formed request completes successfully via {@code complete}. */
    SUCCESSFUL_COMPLETE,

    /** A well-formed request completes successfully via {@code stream}. */
    SUCCESSFUL_STREAM,

    /** The provider returns a response the leaf's translator cannot parse. */
    MALFORMED_RESPONSE,

    /** The provider rejects the call with a rate-limit/throttling response. */
    THROTTLED,

    /** The provider rejects the call for an invalid or missing credential. */
    AUTH_FAILURE,

    /** The transport exceeds its deadline before the provider responds. */
    TIMEOUT,

    /** The call is cancelled by its subscriber while still in flight. */
    CANCELLATION
}
