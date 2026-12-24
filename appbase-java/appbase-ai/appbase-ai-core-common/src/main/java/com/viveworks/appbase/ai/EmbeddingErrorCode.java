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
 * Stable provider-neutral failure taxonomy for embedding operations. Mirrors {@link ChatErrorCode}
 * so a caller already familiar with the chat taxonomy needs nothing new, plus one addition this
 * SPI alone needs: {@link #UNSUPPORTED_CAPABILITY}, for a model selected for embedding that does
 * not actually expose one (Plan: "models that do not expose a capability class report it
 * explicitly as unsupported rather than silently skipping the shared contract row").
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum EmbeddingErrorCode {
    /** Provider authentication failed. */ AUTHENTICATION,
    /** The authenticated principal is not authorized. */ AUTHORIZATION,
    /** The provider rejected the request as invalid. */ INVALID_REQUEST,
    /** The provider throttled the request. */ THROTTLED,
    /** The operation exceeded its time bound. */ TIMEOUT,
    /** The provider or its transport was unavailable. */ PROVIDER_UNAVAILABLE,
    /** The provider returned a malformed or unsupported response. */ INVALID_RESPONSE,
    /** The operation was cancelled. */ CANCELLED,
    /** The selected model does not expose embedding capability. */ UNSUPPORTED_CAPABILITY,
    /** A provider failure has no more specific neutral mapping. */ UNKNOWN
}
