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

import java.io.Serial;

/**
 * Provider-neutral failure reported by an embedding provider leaf. Mirrors
 * {@link ChatProviderException}'s shape exactly -- same secret-safety structure (the inherited
 * message is built solely from {@code errorCode.name()}, never from provider text), same reuse
 * of the AI-layer's single {@link RetryDirective} type, since retry guidance is not
 * chat/embedding-specific.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class EmbeddingProviderException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String provider;
    private final EmbeddingErrorCode errorCode;
    private final RetryDirective retryDirective;

    /**
     * Creates a provider failure whose inherited message is generated solely from the neutral code.
     * Raw provider text is deliberately not accepted or retained.
     *
     * @param provider provider identifier
     * @param errorCode closed provider-neutral error code
     * @param retryDirective bounded retry guidance for a governing layer
     */
    public EmbeddingProviderException(final String provider, final EmbeddingErrorCode errorCode,
                                      final RetryDirective retryDirective)
    {
        super(messageFor(errorCode));
        this.provider = ChatLimits.requireIdentifier(provider, "provider");
        if (errorCode == null) {
            throw new EmbeddingValidationException("errorCode must not be null");
        }
        this.errorCode = errorCode;
        if (retryDirective == null) {
            throw new EmbeddingValidationException("retryDirective must not be null");
        }
        this.retryDirective = retryDirective;
    }

    /**
     * Returns the provider identifier.
     *
     * @return provider identifier
     */
    public String provider() {
        return provider;
    }

    /**
     * Returns the provider-neutral error code.
     *
     * @return provider-neutral error code
     */
    public EmbeddingErrorCode errorCode() {
        return errorCode;
    }

    /**
     * Reports whether retry may be considered by a governing layer.
     *
     * @return whether retry may be considered by a governing layer
     */
    public boolean retryable() {
        return retryDirective.disposition() != RetryDisposition.NON_RETRYABLE;
    }

    /**
     * Returns bounded provider-neutral retry guidance.
     *
     * @return bounded provider-neutral retry guidance
     */
    public RetryDirective retryDirective() {
        return retryDirective;
    }

    /**
     * Returns bounded structural retry state without rendering provider text or the failure message.
     *
     * @return log-safe structural representation
     */
    @Override
    public String toString() {
        return "EmbeddingProviderException{errorCode=" + errorCode +
                ", retryDirective=" + retryDirective + '}';
    }

    private static String messageFor(final EmbeddingErrorCode errorCode) {
        if (errorCode == null) {
            throw new EmbeddingValidationException("errorCode must not be null");
        }
        return "embedding provider failure: " + errorCode.name();
    }
}
