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

package com.viveworks.appbase.client.cloud.azure.openai;

import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import com.viveworks.appbase.client.cloud.core.retry.DefaultCloudRetryClassifier;

/**
 * Azure OpenAI-specific extension of the shared neutral baseline (Plan N01: "a leaf wraps
 * {@code DefaultCloudRetryClassifier} and adds provider-specific classification ... rather than
 * replacing it"). Unlike the GCP and AWS SDKs, the OpenAI Java SDK's exception hierarchy exposes
 * {@code statusCode()} on the shared abstract base {@link OpenAIServiceException} rather than on
 * each concrete subclass, so a single check here covers every HTTP-level failure (400/401/403/
 * etc.) without needing to pattern-match the individual subclasses. {@link OpenAIIoException} is
 * this SDK's separate IO-layer failure type -- like Vertex AI's {@code GenAiIOException}, it does
 * not extend {@link java.io.IOException}, so it is classified here explicitly.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AzureOpenAiRetryClassifier extends DefaultCloudRetryClassifier {

    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;

    @Override
    protected CloudRetryClassification classifyKnownShapes(final Throwable throwable) {
        if (throwable instanceof OpenAIServiceException exception) {
            final int status = exception.statusCode();
            if (status == HTTP_TOO_MANY_REQUESTS) {
                return CloudRetryClassification.RETRYABLE_THROTTLED;
            }
            if (status >= HTTP_INTERNAL_SERVER_ERROR) {
                return CloudRetryClassification.RETRYABLE_TRANSIENT;
            }
            return CloudRetryClassification.NON_RETRYABLE;
        }
        if (throwable instanceof OpenAIIoException) {
            return CloudRetryClassification.RETRYABLE_TRANSIENT;
        }
        return CloudRetryClassification.UNKNOWN;
    }
}
