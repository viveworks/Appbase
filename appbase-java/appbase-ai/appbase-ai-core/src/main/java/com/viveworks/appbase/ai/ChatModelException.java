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
 * The root of the governed {@link ChatModel} error hierarchy: either a {@link ChatValidationException}
 * (the provider-neutral request itself was rejected, before any provider I/O) or a
 * {@link ChatProviderException} (a provider leaf's own translated failure). Sealed so callers can
 * switch exhaustively over the two cases. Unchecked, since both propagate through {@code Mono}/{@code Flux}
 * error signals rather than through checked exception specifications.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public sealed abstract class ChatModelException extends RuntimeException
        permits ChatValidationException, ChatProviderException {

    protected ChatModelException(final String message) {
        super(message);
    }

    protected ChatModelException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
