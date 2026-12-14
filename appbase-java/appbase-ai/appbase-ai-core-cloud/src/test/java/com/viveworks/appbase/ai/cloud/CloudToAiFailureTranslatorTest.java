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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.RetryDisposition;
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class CloudToAiFailureTranslatorTest {

    @ParameterizedTest
    @EnumSource(value = CloudRetryClassification.class,
            names = {"RETRYABLE_TRANSIENT", "RETRYABLE_THROTTLED"})
    void retryableClassificationsMapToARetryableDirective(final CloudRetryClassification classification) {
        final RetryDirective directive = CloudToAiFailureTranslator.toRetryDirective(classification);
        Assertions.assertEquals(RetryDisposition.RETRYABLE_DELAY_UNKNOWN, directive.disposition());
    }

    @ParameterizedTest
    @EnumSource(value = CloudRetryClassification.class, names = {"NON_RETRYABLE", "UNKNOWN"})
    void nonRetryableOrUnknownClassificationsFailClosedToNonRetryable(final CloudRetryClassification classification) {
        final RetryDirective directive = CloudToAiFailureTranslator.toRetryDirective(classification);
        Assertions.assertEquals(RetryDisposition.NON_RETRYABLE, directive.disposition());
    }

    @ParameterizedTest
    @EnumSource(CloudRetryClassification.class)
    void everyClassificationProducesANonNullDirective(final CloudRetryClassification classification) {
        Assertions.assertNotNull(CloudToAiFailureTranslator.toRetryDirective(classification));
    }

    @Test
    void toRetryDirectiveFailsClosedOnANullClassification() {
        Assertions.assertThrows(RuntimeException.class, () -> CloudToAiFailureTranslator.toRetryDirective(null));
    }

    @ParameterizedTest
    @EnumSource(CloudRetryClassification.class)
    void toProviderExceptionCarriesTheGivenProviderAndErrorCode(final CloudRetryClassification classification) {
        final ChatProviderException exception = CloudToAiFailureTranslator.toProviderException(
                "bedrock", ChatErrorCode.THROTTLED, classification);
        Assertions.assertEquals("bedrock", exception.provider());
        Assertions.assertEquals(ChatErrorCode.THROTTLED, exception.errorCode());
    }

    @ParameterizedTest
    @EnumSource(CloudRetryClassification.class)
    void toProviderExceptionNeverEmbedsAnyExternalCauseText(final CloudRetryClassification classification) {
        final ChatProviderException exception = CloudToAiFailureTranslator.toProviderException(
                "bedrock", ChatErrorCode.UNKNOWN, classification);
        Assertions.assertNull(exception.getCause(),
                "a translated failure must carry no cause chain back to the originating Cloud failure");
    }

    @Test
    void toProviderExceptionFailsClosedOnANullErrorCode() {
        Assertions.assertThrows(RuntimeException.class, () -> CloudToAiFailureTranslator.toProviderException(
                "bedrock", null, CloudRetryClassification.UNKNOWN));
    }
}
