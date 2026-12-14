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

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

/**
 * Provider-SDK-agnostic baseline {@link CloudRetryClassifier}: the shapes every provider's
 * failures eventually bottom out in regardless of SDK (a timeout, an I/O break), classified
 * {@link CloudRetryClassification#RETRYABLE_TRANSIENT}; anything else is
 * {@link CloudRetryClassification#UNKNOWN} (never guessed retryable). A leaf wraps this and
 * adds provider-specific classification (throttling responses, permission errors, ...) rather
 * than replacing it -- see {@link #classifyKnownShapes}, the protected extension point.
 *
 * <p>{@link InterruptedException} is deliberately {@link CloudRetryClassification#NON_RETRYABLE},
 * not transient: an interrupt is the caller's cancellation signal, and retrying it would consume
 * that signal and risk repeating the cloud side effect after the caller already asked to stop
 * (#3359's deadline/cancellation scope). Treat it as terminal and let it propagate.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public class DefaultCloudRetryClassifier implements CloudRetryClassifier {

    @Override
    public final CloudRetryClassification classify(final Throwable throwable) {
        if (throwable == null) {
            return CloudRetryClassification.UNKNOWN;
        }
        if (throwable instanceof InterruptedException) {
            return CloudRetryClassification.NON_RETRYABLE;
        }
        if (throwable instanceof TimeoutException ||
                throwable instanceof SocketTimeoutException ||
                throwable instanceof IOException)
        {
            return CloudRetryClassification.RETRYABLE_TRANSIENT;
        }
        return classifyKnownShapes(throwable);
    }

    /**
     * Extension point for a subclass's provider-specific classification, consulted only after
     * this class's own neutral shapes are ruled out. Default: {@link CloudRetryClassification#UNKNOWN}.
     *
     * @param throwable a throwable not already classified by the neutral baseline
     * @return the subclass's more specific classification, or {@code UNKNOWN}
     */
    protected CloudRetryClassification classifyKnownShapes(final Throwable throwable) {
        return CloudRetryClassification.UNKNOWN;
    }
}
