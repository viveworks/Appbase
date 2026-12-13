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

package com.viveworks.appbase.ai.conformance;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * The N04 plan task's "shared conformance kit": one fixed set of behavioral assertions every
 * provider leaf's {@code ChatModel} must satisfy, run identically against every leaf by extending
 * this class and implementing {@link #modelFor(ConformanceScenario)} and {@link #conformanceRequest()}
 * with that leaf's own stub transport. Published as this module's test-jar so no leaf duplicates it.
 *
 * <p>This kit asserts the provider-neutral shape of each outcome (a {@link ChatProviderException},
 * its {@link ChatProviderException#retryable()} flag, a non-null {@code usage}), never a specific
 * provider's wire format; mapping a real malformed response, throttling header, or timeout into the
 * scenario a leaf's test wants is that leaf's own test setup, not this kit's concern.
 */
public abstract class ChatModelConformanceKit {

    private static final Duration VERIFY_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Supplies a {@code ChatModel} configured, via this leaf's own stub transport, to exhibit
     * {@code scenario} on the next call.
     *
     * @param scenario which scenario the returned model must exhibit
     * @return the configured model
     */
    protected abstract ChatModel modelFor(ConformanceScenario scenario);

    /**
     * Supplies a structurally valid request to drive every scenario with.
     *
     * @return the request
     */
    protected abstract ChatRequest conformanceRequest();

    @Test
    void successfulCompleteReturnsAResponseCarryingNonNegativeUsage() {
        final ChatModel model = modelFor(ConformanceScenario.SUCCESSFUL_COMPLETE);
        final ChatResponse response = model.complete(conformanceRequest()).block(VERIFY_TIMEOUT);
        assertNotNull(response);
        assertNotNull(response.finishReason());
        assertNotNull(response.usage());
        assertTrue(response.usage().totalTokens() >= 0);
        assertTrue(response.usage().costUsd().signum() >= 0);
    }

    @Test
    void successfulStreamEndsWithATerminalChunkCarryingNonNegativeUsage() {
        final ChatModel model = modelFor(ConformanceScenario.SUCCESSFUL_STREAM);
        final List<ChatChunk> chunks = model.stream(conformanceRequest()).collectList().block(VERIFY_TIMEOUT);
        assertNotNull(chunks);
        assertFalse(chunks.isEmpty());
        final ChatChunk terminal = chunks.get(chunks.size() - 1);
        assertTrue(terminal.isTerminal());
        assertNotNull(terminal.usage());
        assertTrue(terminal.usage().totalTokens() >= 0);
    }

    @Test
    void malformedResponseIsReportedAsAProviderNeutralErrorNeverARawSdkOrIoException() {
        final ChatModel model = modelFor(ConformanceScenario.MALFORMED_RESPONSE);
        StepVerifier.create(model.complete(conformanceRequest()))
                .expectErrorMatches(error -> error instanceof ChatProviderException)
                .verify(VERIFY_TIMEOUT);
    }

    @Test
    void throttlingIsReportedAsARetryableProviderError() {
        final ChatModel model = modelFor(ConformanceScenario.THROTTLED);
        StepVerifier.create(model.complete(conformanceRequest()))
                .expectErrorMatches(error -> error instanceof ChatProviderException providerError
                        && providerError.retryable())
                .verify(VERIFY_TIMEOUT);
    }

    @Test
    void authFailureIsReportedAsANonRetryableProviderError() {
        final ChatModel model = modelFor(ConformanceScenario.AUTH_FAILURE);
        StepVerifier.create(model.complete(conformanceRequest()))
                .expectErrorMatches(error -> error instanceof ChatProviderException providerError
                        && !providerError.retryable())
                .verify(VERIFY_TIMEOUT);
    }

    @Test
    void timeoutIsReportedAsAProviderNeutralErrorNeverAnUncaughtTimeoutException() {
        final ChatModel model = modelFor(ConformanceScenario.TIMEOUT);
        StepVerifier.create(model.complete(conformanceRequest()))
                .expectErrorMatches(error -> error instanceof ChatProviderException)
                .verify(VERIFY_TIMEOUT);
    }

    @Test
    void cancellingAnInFlightCompleteCompletesCleanlyWithoutThrowing() {
        final ChatModel model = modelFor(ConformanceScenario.CANCELLATION);
        StepVerifier.create(model.complete(conformanceRequest())).thenCancel().verify(VERIFY_TIMEOUT);
    }
}
