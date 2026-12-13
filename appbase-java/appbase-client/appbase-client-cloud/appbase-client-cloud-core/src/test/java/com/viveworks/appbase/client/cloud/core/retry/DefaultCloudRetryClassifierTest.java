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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class DefaultCloudRetryClassifierTest {

    private final DefaultCloudRetryClassifier classifier = new DefaultCloudRetryClassifier();

    @Test
    void classifiesTimeoutsAndIoFailuresAsRetryableTransient() {
        Assertions.assertEquals(
                CloudRetryClassification.RETRYABLE_TRANSIENT, classifier.classify(new TimeoutException()));
        Assertions.assertEquals(
                CloudRetryClassification.RETRYABLE_TRANSIENT, classifier.classify(new SocketTimeoutException()));
        Assertions.assertEquals(CloudRetryClassification.RETRYABLE_TRANSIENT, classifier.classify(new IOException()));
    }

    /** H4: interruption is the caller's cancellation signal -- retrying it would consume that signal. */
    @Test
    void classifiesInterruptionAsNonRetryableNotTransient() {
        Assertions.assertEquals(CloudRetryClassification.NON_RETRYABLE, classifier.classify(new InterruptedException()));
    }

    @Test
    void classifiesAnUnrecognizedFailureAsUnknownNeverGuessingRetryable() {
        Assertions.assertEquals(
                CloudRetryClassification.UNKNOWN, classifier.classify(new IllegalStateException("not a known shape")));
    }

    @Test
    void classifiesNullAsUnknown() {
        Assertions.assertEquals(CloudRetryClassification.UNKNOWN, classifier.classify(null));
    }

    @Test
    void aSubclassCanExtendClassificationForProviderSpecificShapes() {
        final class ThrottledException extends RuntimeException {
        }

        final DefaultCloudRetryClassifier withThrottling = new DefaultCloudRetryClassifier() {
            @Override
            protected CloudRetryClassification classifyKnownShapes(final Throwable throwable) {
                return throwable instanceof ThrottledException ?
                        CloudRetryClassification.RETRYABLE_THROTTLED :
                        CloudRetryClassification.UNKNOWN;
            }
        };

        Assertions.assertEquals(
                CloudRetryClassification.RETRYABLE_THROTTLED, withThrottling.classify(new ThrottledException()));
        // the neutral baseline still wins first, even on a subclass
        Assertions.assertEquals(
                CloudRetryClassification.RETRYABLE_TRANSIENT, withThrottling.classify(new TimeoutException()));
    }
}
