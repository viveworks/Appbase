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

package com.viveworks.appbase.client.cloud.gcp.vertexai;

import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import com.viveworks.appbase.client.cloud.core.retry.DefaultCloudRetryClassifier;

/**
 * Vertex AI-specific extension of the shared neutral baseline (Plan N01: "a leaf wraps
 * {@code DefaultCloudRetryClassifier} and adds provider-specific classification ... rather than
 * replacing it"). {@link ApiException#code()} is classified by HTTP-equivalent status, the same
 * way {@code BedrockRetryClassifier} classifies {@code AwsServiceException}; the Google Gen AI
 * SDK's own javadoc does not explicitly state {@code code()} equals the HTTP status (confirmed
 * absent from the published javadoc text at the time this leaf was written), but every example
 * and the class's own description ("status code from the API response") point to exactly that,
 * and there is no documented alternative accessor. {@link GenAiIOException} is this SDK's
 * separate IO-layer failure type -- it does not extend {@link java.io.IOException} the way the
 * shared baseline's own neutral shapes expect, so it is classified here explicitly rather than
 * falling through to {@code UNKNOWN}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class VertexAiRetryClassifier extends DefaultCloudRetryClassifier {

    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;

    @Override
    protected CloudRetryClassification classifyKnownShapes(final Throwable throwable) {
        if (throwable instanceof ApiException exception) {
            final int status = exception.code();
            if (status == HTTP_TOO_MANY_REQUESTS) {
                return CloudRetryClassification.RETRYABLE_THROTTLED;
            }
            if (status >= HTTP_INTERNAL_SERVER_ERROR) {
                return CloudRetryClassification.RETRYABLE_TRANSIENT;
            }
            return CloudRetryClassification.NON_RETRYABLE;
        }
        if (throwable instanceof GenAiIOException) {
            return CloudRetryClassification.RETRYABLE_TRANSIENT;
        }
        return CloudRetryClassification.UNKNOWN;
    }
}
