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

package com.viveworks.appbase.client.cloud.aws.lambda;

import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AwsLambdaRetryClassifierTest {

    private final AwsLambdaRetryClassifier classifier = new AwsLambdaRetryClassifier();

    @Test
    void throttlingException_classifiesAsRetryableThrottled() {
        assertEquals(CloudRetryClassification.RETRYABLE_THROTTLED,
                classifier.classify(new AwsLambdaThrottlingException("req-1")));
    }

    @Test
    void retryAfterHint_isOptionalAndRejectsNegativeValues() {
        assertFalse(new AwsLambdaThrottlingException("req-1").getRetryAfterSeconds().isPresent());
        assertThrows(IllegalArgumentException.class, () -> new AwsLambdaThrottlingException("req-1", -1));
    }

    @Test
    void neutralBaselineShapes_stillClassifyThroughTheInheritedDefault() {
        // this class adds Lambda-specific knowledge; it must not have broken the neutral
        // baseline DefaultCloudRetryClassifier already provides for every leaf.
        assertEquals(CloudRetryClassification.RETRYABLE_TRANSIENT, classifier.classify(new IOException("reset")));
    }

    @Test
    void unrecognizedShape_classifiesAsUnknown_neverGuessedRetryable() {
        assertEquals(CloudRetryClassification.UNKNOWN, classifier.classify(new RuntimeException("unrecognized")));
    }
}
