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

package com.viveworks.appbase.ai.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.Usage;
import com.viveworks.appbase.ai.redaction.BoundedRedactionPolicy;
import com.viveworks.appbase.ai.redaction.RedactionPolicy;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** Seeded-PII-corpus and interception-order tests for {@link ObservableChatModel}. */
class ObservableChatModelTest {

    private static final RedactionPolicy REDACTION_POLICY = BoundedRedactionPolicy.withDefaultRules(10_000);
    private static final String SEEDED_SECRET_EMAIL = "victim@example.com";

    private static ChatRequest aRequestContaining(final String content) {
        return new ChatRequest(
                "stub-model", List.of(new ChatMessage(ChatRole.USER, content)), null, null, Map.of());
    }

    @Test
    void aSuccessfulCompleteRecordsARedactedRequestAndResponseEventAndOneSuccessSignal() {
        final Usage usage = new Usage(10, 5, 15, new BigDecimal("0.02"));
        final ChatResponse response =
                new ChatResponse(new ChatMessage(ChatRole.ASSISTANT, "ok " + SEEDED_SECRET_EMAIL),
                        FinishReason.STOP, usage);
        final TestChatModel delegate = new TestChatModel(Mono.just(response), Flux.empty());
        final RecordingTelemetrySink sink = new RecordingTelemetrySink();
        final ChatModel model = new ObservableChatModel(delegate, REDACTION_POLICY, sink);

        StepVerifier.create(model.complete(aRequestContaining("my email is " + SEEDED_SECRET_EMAIL)))
                .expectNext(response)
                .verifyComplete();

        assertEquals(2, sink.events().size());
        assertEquals(EventStage.REQUEST, sink.events().get(0).stage());
        assertFalse(sink.events().get(0).redactedSummary().contains(SEEDED_SECRET_EMAIL));
        assertEquals(EventStage.RESPONSE, sink.events().get(1).stage());
        assertFalse(sink.events().get(1).redactedSummary().contains(SEEDED_SECRET_EMAIL));

        assertEquals(1, sink.calls().size());
        final CallSignal signal = sink.calls().get(0);
        assertEquals("test-provider", signal.provider());
        assertEquals("stub-model", signal.model());
        assertEquals(CallOutcome.SUCCESS, signal.outcome());
        assertEquals(usage, signal.usage());
    }

    @Test
    void aFailedCompleteRecordsARedactedErrorEventAndOneErrorSignalAndStillPropagatesTheError() {
        final ChatProviderException providerError = new ChatProviderException(
                "test-provider", "AUTH", "rejected token for " + SEEDED_SECRET_EMAIL, false);
        final TestChatModel delegate = new TestChatModel(Mono.error(providerError), Flux.empty());
        final RecordingTelemetrySink sink = new RecordingTelemetrySink();
        final ChatModel model = new ObservableChatModel(delegate, REDACTION_POLICY, sink);

        StepVerifier.create(model.complete(aRequestContaining("hello")))
                .expectErrorMatches(providerError::equals)
                .verify();

        assertEquals(2, sink.events().size());
        assertEquals(EventStage.ERROR, sink.events().get(1).stage());
        assertFalse(sink.events().get(1).redactedSummary().contains(SEEDED_SECRET_EMAIL));
        assertTrue(sink.events().get(1).redactedSummary().contains("[REDACTED:EMAIL]"));

        assertEquals(1, sink.calls().size());
        assertEquals(CallOutcome.ERROR, sink.calls().get(0).outcome());
    }

    @Test
    void cancellingAnInFlightCompleteRecordsExactlyOneCancelledSignalWithNoContentLeak() {
        final TestChatModel delegate = new TestChatModel(Mono.never(), Flux.never());
        final RecordingTelemetrySink sink = new RecordingTelemetrySink();
        final ChatModel model = new ObservableChatModel(delegate, REDACTION_POLICY, sink);

        StepVerifier.create(model.complete(aRequestContaining("hello")))
                .thenCancel()
                .verify(Duration.ofSeconds(5));

        assertEquals(1, sink.calls().size());
        assertEquals(CallOutcome.CANCELLED, sink.calls().get(0).outcome());
        assertEquals(2, sink.events().size());
        assertEquals(EventStage.CANCELLED, sink.events().get(1).stage());
    }

    @Test
    void aSuccessfulStreamRecordsARedactedEventPerChunkAndOneSuccessSignalWithTheTerminalUsage() {
        final ChatChunk first = new ChatChunk("here is " + SEEDED_SECRET_EMAIL, null, null);
        final Usage usage = new Usage(3, 2, 5, new BigDecimal("0.01"));
        final ChatChunk terminal = new ChatChunk("", FinishReason.STOP, usage);
        final TestChatModel delegate = new TestChatModel(Mono.empty(), Flux.just(first, terminal));
        final RecordingTelemetrySink sink = new RecordingTelemetrySink();
        final ChatModel model = new ObservableChatModel(delegate, REDACTION_POLICY, sink);

        StepVerifier.create(model.stream(aRequestContaining("hello")))
                .expectNext(first)
                .expectNext(terminal)
                .verifyComplete();

        // one REQUEST event plus one CHUNK event per emitted chunk
        assertEquals(3, sink.events().size());
        assertEquals(EventStage.CHUNK, sink.events().get(1).stage());
        assertFalse(sink.events().get(1).redactedSummary().contains(SEEDED_SECRET_EMAIL));

        assertEquals(1, sink.calls().size());
        assertEquals(CallOutcome.SUCCESS, sink.calls().get(0).outcome());
        assertEquals(usage, sink.calls().get(0).usage());
    }

    @Test
    void capabilitiesDelegatesUnchanged() {
        final TestChatModel delegate = new TestChatModel(Mono.empty(), Flux.empty());
        final ChatModel model =
                new ObservableChatModel(delegate, REDACTION_POLICY, new RecordingTelemetrySink());
        assertInstanceOf(ChatModelCapabilities.class, model.capabilities());
        assertEquals("test-provider", model.capabilities().providerName());
    }
}
