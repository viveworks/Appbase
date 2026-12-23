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

package com.viveworks.appbase.client.cloud.aws.bedrock;

import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import com.viveworks.appbase.client.cloud.core.retry.DefaultCloudRetryClassifier;
import software.amazon.awssdk.awscore.exception.AwsServiceException;

/**
 * Bedrock-specific extension of the shared neutral baseline (Plan N01: "a leaf wraps
 * {@code DefaultCloudRetryClassifier} and adds provider-specific classification... rather than
 * replacing it"). Classifies purely by HTTP status, like every other Bedrock Runtime error
 * (throttling, validation, access-denied, service-unavailable, ...) extends
 * {@code BedrockRuntimeException}, itself an {@link AwsServiceException}, with the status already
 * populated -- there is no documented Bedrock-specific retry-after value to extract the way some
 * REST APIs expose one, so a 429 is reported {@code RETRYABLE_THROTTLED} with no delay guidance
 * rather than guessing at an unconfirmed header.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class BedrockRetryClassifier extends DefaultCloudRetryClassifier {

    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int HTTP_INTERNAL_SERVER_ERROR = 500;

    @Override
    protected CloudRetryClassification classifyKnownShapes(final Throwable throwable) {
        if (throwable instanceof AwsServiceException exception) {
            final int status = exception.statusCode();
            if (status == HTTP_TOO_MANY_REQUESTS) {
                return CloudRetryClassification.RETRYABLE_THROTTLED;
            }
            if (status >= HTTP_INTERNAL_SERVER_ERROR) {
                return CloudRetryClassification.RETRYABLE_TRANSIENT;
            }
            return CloudRetryClassification.NON_RETRYABLE;
        }
        return CloudRetryClassification.UNKNOWN;
    }
}
