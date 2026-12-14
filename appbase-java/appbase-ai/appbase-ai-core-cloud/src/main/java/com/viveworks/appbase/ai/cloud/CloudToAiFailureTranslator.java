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
import com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassification;
import com.viveworks.appbase.core.util.AppbaseUtil;

/**
 * Translates a Cloud-layer retry classification into the AI-layer's own {@link RetryDirective},
 * and builds the resulting {@link ChatProviderException} -- the one shared mapping every leaf
 * uses instead of each inventing its own (Plan N01: "define AI-side adapters for ... typed Cloud
 * failures"). {@link ChatErrorCode} itself stays leaf-supplied: only the leaf's own provider SDK
 * knows whether a given failure is e.g. {@code AUTHENTICATION} or {@code INVALID_REQUEST}, the
 * same way a leaf supplies provider-SDK-specific knowledge to a
 * {@link com.viveworks.appbase.client.cloud.core.retry.CloudRetryClassifier} rather than this
 * type guessing it.
 *
 * <p>Secret-safety is structural, not a convention: {@link ChatProviderException}'s own
 * constructor builds its message solely from {@code errorCode.name()}, never from a raw cause's
 * message, so nothing this translator produces can carry provider-text or credential material
 * forward (Spec AC4: "stable, secret-safe errors").
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class CloudToAiFailureTranslator {

    private CloudToAiFailureTranslator() {
    }

    /**
     * Maps a Cloud-layer retry classification to the AI-layer's own retry guidance. Exhaustive by
     * construction (no {@code default} branch) so a new {@link CloudRetryClassification} value
     * fails this module's build instead of silently falling through.
     *
     * @param classification the Cloud-layer classification
     * @return the equivalent AI-layer retry directive
     */
    public static RetryDirective toRetryDirective(final CloudRetryClassification classification) {
        AppbaseUtil.notNull(classification, "classification");
        return switch (classification) {
            case RETRYABLE_TRANSIENT, RETRYABLE_THROTTLED -> RetryDirective.retryableDelayUnknown();
            // UNKNOWN is treated exactly like NON_RETRYABLE: fail closed, never guess retryable,
            // matching CloudRetryClassification#UNKNOWN's own documented behavior.
            case NON_RETRYABLE, UNKNOWN -> RetryDirective.nonRetryable();
        };
    }

    /**
     * Builds the neutral failure a leaf's {@code complete}/{@code stream} publisher should emit
     * for a Cloud-layer failure, in place of the raw
     * {@link com.viveworks.appbase.client.cloud.core.error.CloudClientException}.
     *
     * @param provider provider identifier (e.g. {@code "bedrock"})
     * @param errorCode the leaf's own neutral classification of the underlying failure
     * @param classification the Cloud-layer retry classification for the same failure
     * @return a secret-safe provider exception ready to surface to the caller
     */
    public static ChatProviderException toProviderException(
            final String provider, final ChatErrorCode errorCode, final CloudRetryClassification classification)
    {
        AppbaseUtil.notNull(errorCode, "errorCode");
        return new ChatProviderException(provider, errorCode, toRetryDirective(classification));
    }
}
