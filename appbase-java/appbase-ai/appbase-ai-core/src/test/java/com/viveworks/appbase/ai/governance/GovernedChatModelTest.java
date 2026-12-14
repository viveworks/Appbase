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

package com.viveworks.appbase.ai.governance;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GovernedChatModelTest {

    private static final String PII = "jane@example.com called 416-555-0199; safe words";
    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, PII, Map.of())), Map.of());
    private static final ChatModelCapabilities CAPABILITIES = new ChatModelCapabilities(
            "provider", "model-1", Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));

    @Test
    void test_AC3294_1_requestResponseChunksAndTelemetryAreSafe() {
        final AtomicReference<ChatRequest> providerRequest = new AtomicReference<>();
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatResponse response = response(PII);
        final List<ChatChunk> chunks = List.of(chunk(0, PII, false), chunk(1, PII, true));
        final ChatModel delegate = model(providerRequest, Mono.just(response), Flux.fromIterable(chunks));
        final AtomicLong time = new AtomicLong(10);
        final GovernedChatModel governed = new GovernedChatModel(delegate,
                new DefaultChatRedactor(), events::add, () -> time.getAndAdd(5));

        StepVerifier.create(governed.complete(REQUEST))
                .assertNext(value -> assertSafe(value.message().content()))
                .verifyComplete();
        StepVerifier.create(governed.stream(REQUEST))
                .assertNext(value -> assertRedactedPii(value.content()))
                .assertNext(value -> assertRedactedPii(value.content()))
                .verifyComplete();

        assertSafe(providerRequest.get().messages().get(0).content());
        assertEquals(2, events.size());
        assertEquals(ChatTelemetryEvent.Operation.COMPLETE, events.get(0).operation());
        assertEquals(ChatTelemetryEvent.Operation.STREAM, events.get(1).operation());
        assertEquals(ChatTelemetryEvent.Outcome.SUCCESS, events.get(0).outcome());
        assertEquals("other", events.get(0).provider());
        assertEquals("other", events.get(0).model());
        assertEquals(Optional.of(new TokenUsage(2, 3)), events.get(0).usage());
        events.forEach(event -> {
            assertFalse(event.toString().contains("jane@example.com"));
            assertFalse(event.toString().contains("416-555-0199"));
            assertFalse(event.toString().contains("request-1"));
        });
    }

    @Test
    void test_AC3294_2_redactionFailureIsFailClosedBeforeProviderInvocation() {
        final AtomicBoolean invoked = new AtomicBoolean();
        final ChatModel delegate = model(new AtomicReference<>(), Mono.defer(() -> {
            invoked.set(true);
            return Mono.just(response("unsafe"));
        }), Flux.never());
        final ChatRedactor failing = new ChatRedactor() {
            @Override
            public ChatRequest redactRequest(final ChatRequest request) {
                throw new IllegalStateException("failed with jane@example.com");
            }

            @Override
            public ChatResponse redactResponse(final ChatResponse response) {
                return response;
            }

            @Override
            public ChatChunk redactChunk(final ChatChunk chunk) {
                return chunk;
            }

            @Override
            public RuntimeException redactFailure(final Throwable failure) {
                return new IllegalStateException("jane@example.com");
            }
        };
        final GovernedChatModel governed = new GovernedChatModel(delegate, failing,
                ChatTelemetry.NOOP);

        StepVerifier.create(governed.complete(REQUEST))
                .expectErrorSatisfies(failure -> {
                    assertInstanceOf(ChatRedactionException.class, failure);
                    assertFalse(failure.toString().contains("jane@example.com"));
                })
                .verify();
        assertFalse(invoked.get());
    }

    @Test
    void test_AC3294_3_interceptorOrderAndCancellationCannotBypassSinks() {
        final List<String> order = new ArrayList<>();
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final DefaultChatRedactor selective = new DefaultChatRedactor();
        final ChatRedactor ordered = new ChatRedactor() {
            @Override
            public ChatRequest redactRequest(final ChatRequest request) {
                order.add("redact-request");
                return selective.redactRequest(request);
            }

            @Override
            public ChatResponse redactResponse(final ChatResponse response) {
                return selective.redactResponse(response);
            }

            @Override
            public ChatChunk redactChunk(final ChatChunk chunk) {
                order.add("redact-chunk");
                return selective.redactChunk(chunk);
            }

            @Override
            public RuntimeException redactFailure(final Throwable failure) {
                return selective.redactFailure(failure);
            }

            @Override
            public ChatStreamRedactor newStreamRedactor() {
                final ChatStreamRedactor stream = selective.newStreamRedactor();
                return new ChatStreamRedactor() {
                    @Override
                    public List<ChatChunk> redact(final ChatChunk chunk) {
                        order.add("redact-chunk");
                        return stream.redact(chunk);
                    }

                    @Override
                    public List<ChatChunk> complete() {
                        return stream.complete();
                    }

                    @Override
                    public void cancel() {
                        stream.cancel();
                    }
                };
            }
        };
        final ChatModel delegate = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return CAPABILITIES;
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return Mono.never();
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                order.add("provider");
                assertSafe(request.messages().get(0).content());
                return Flux.concat(Flux.just(chunk(0, PII, false)), Flux.never());
            }
        };
        final GovernedChatModel governed = new GovernedChatModel(delegate, ordered, events::add);

        StepVerifier.create(governed.stream(REQUEST))
                .assertNext(value -> assertRedactedPii(value.content()))
                .thenCancel()
                .verify();

        assertEquals(List.of("redact-request", "provider", "redact-chunk"), order);
        assertEquals(1, events.size());
        assertEquals(ChatTelemetryEvent.Outcome.CANCELLED, events.get(0).outcome());
        assertTrue(events.get(0).usage().isEmpty());
    }

    @Test
    void test_AC3294_1_sensitiveValuesSplitAtEveryBoundaryRemainRedacted() {
        assertEverySplitIsSafe("jane@example.com", "[REDACTED_EMAIL]", "jane@", "example.com");
        assertEverySplitIsSafe("416-555-0199", "[REDACTED_PHONE]", "416-", "555-0199");
        assertEverySplitIsSafe("4165550199", "[REDACTED_PHONE]", "416555", "5550199");
        assertEverySplitIsSafe("123-45-6789", "[REDACTED_SSN]", "123-45", "45-6789");
        assertEverySplitIsSafe("Bearer abc.def-123", "Bearer [REDACTED_TOKEN]", "abc.def");
        assertEverySplitIsSafe("api_key=raw-secret", "api_key=[REDACTED_SECRET]", "raw-secret");
        assertEverySplitIsSafe("password: raw-secret", "password=[REDACTED_SECRET]", "raw-secret");
        assertEverySplitIsSafe("sk-abcdefghijklmnop", "[REDACTED_PROVIDER_KEY]", "sk-abc");
        assertEverySplitIsSafe("eyJabcd.abcdefgh.ijklmnop", "[REDACTED_JWT]", "eyJabcd");
        assertEverySplitIsSafe("-----BEGIN PRIVATE KEY-----secret-----END PRIVATE KEY-----",
                "[REDACTED_PEM]", "BEGIN PRIVATE", "secret", "END PRIVATE");

        assertEveryThreeWaySplitIsSafe("jane@example.com", "[REDACTED_EMAIL]", "jane@");
        assertEveryThreeWaySplitIsSafe("416-555-0199", "[REDACTED_PHONE]", "416-");
        assertEveryThreeWaySplitIsSafe("api_key=raw-secret", "[REDACTED_SECRET]", "raw-secret");
        assertEveryThreeWaySplitIsSafe("sk-abcdefghijklmnop",
                "[REDACTED_PROVIDER_KEY]", "sk-abc");
    }

    @Test
    void test_AC3294_2_candidateOverflowFailsClosedAndCancelsProvider() {
        assertOverflowFailsClosed("a".repeat(
                DefaultChatRedactor.MAX_STREAM_CANDIDATE_LENGTH + 1));
        assertOverflowFailsClosed("Bearer " + "x".repeat(
                DefaultChatRedactor.MAX_STREAM_CANDIDATE_LENGTH + 1));
    }

    private static void assertOverflowFailsClosed(final String candidateContent) {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatChunk candidate = chunk(0, "prefix " + candidateContent, false);
        final ChatModel delegate = model(new AtomicReference<>(), Mono.never(),
                Flux.concat(Flux.just(candidate), Flux.<ChatChunk>never())
                        .doOnCancel(() -> cancelled.set(true)));
        final GovernedChatModel governed = new GovernedChatModel(delegate,
                new DefaultChatRedactor(), events::add);

        StepVerifier.create(governed.stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();

        assertTrue(cancelled.get());
        assertEquals(1, events.size());
        assertEquals(ChatTelemetryEvent.Outcome.ERROR, events.get(0).outcome());
    }

    @Test
    void test_AC3294_3_cancellationClearsDelayedSensitiveSuffix() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        final ChatModel delegate = model(new AtomicReference<>(), Mono.never(),
                Flux.concat(Flux.just(chunk(0, "visible jane@", false)),
                        Flux.<ChatChunk>never()).doOnCancel(() -> cancelled.set(true)));
        final GovernedChatModel governed = new GovernedChatModel(delegate,
                new DefaultChatRedactor(), events::add);

        StepVerifier.create(governed.stream(REQUEST))
                .assertNext(value -> {
                    assertEquals("visible ", value.content());
                    assertFalse(value.content().contains("jane@"));
                })
                .thenCancel()
                .verify();

        assertTrue(cancelled.get());
        assertEquals(1, events.size());
        assertEquals(ChatTelemetryEvent.Outcome.CANCELLED, events.get(0).outcome());
    }

    @Test
    void test_AC3294_2_nullRedactorOutputAndSynchronousDelegateFailureAreSafe() {
        final AtomicBoolean nullRequestInvoked = new AtomicBoolean();
        final ChatRedactor nullRequest = new ForwardingRedactor() {
            @Override public ChatRequest redactRequest(final ChatRequest request) { return null; }
        };
        final GovernedChatModel nullRequestGoverned = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.defer(() -> {
                    nullRequestInvoked.set(true);
                    return Mono.just(response(PII));
                }), Flux.never()), nullRequest, ChatTelemetry.NOOP);
        StepVerifier.create(nullRequestGoverned.complete(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();
        assertFalse(nullRequestInvoked.get());

        final ChatRedactor nullResponse = new ForwardingRedactor() {
            @Override public ChatResponse redactResponse(final ChatResponse response) { return null; }
        };
        final GovernedChatModel nullGoverned = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.just(response(PII)), Flux.never()),
                nullResponse, ChatTelemetry.NOOP);
        StepVerifier.create(nullGoverned.complete(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();

        final ChatRedactor nullStream = new ForwardingRedactor() {
            @Override public ChatStreamRedactor newStreamRedactor() { return null; }
        };
        final GovernedChatModel nullStreamGoverned = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), Flux.just(chunk(0, PII, true))),
                nullStream, ChatTelemetry.NOOP);
        StepVerifier.create(nullStreamGoverned.stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();

        final ChatModel throwing = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return CAPABILITIES;
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                throw new IllegalStateException("jane@example.com");
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                throw new IllegalStateException("jane@example.com");
            }
        };
        final GovernedChatModel governed = new GovernedChatModel(throwing,
                new DefaultChatRedactor(), ChatTelemetry.NOOP);
        StepVerifier.create(governed.complete(REQUEST))
                .expectErrorSatisfies(failure -> {
                    assertInstanceOf(ChatRedactionException.class, failure);
                    assertFalse(failure.toString().contains("jane@example.com"));
                })
                .verify();

        final ChatProviderException contaminatedProvider = new ChatProviderException(
                "provider", ChatErrorCode.UNKNOWN, RetryDirective.nonRetryable());
        contaminatedProvider.initCause(new IllegalStateException("raw-secret"));
        contaminatedProvider.addSuppressed(new IllegalStateException("jane@example.com"));
        final ChatRedactor passThroughProviderFailure = new ForwardingRedactor() {
            @Override public RuntimeException redactFailure(final Throwable failure) {
                return (RuntimeException) failure;
            }
        };
        final GovernedChatModel providerFailure = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.error(contaminatedProvider), Flux.never()),
                passThroughProviderFailure, ChatTelemetry.NOOP);
        StepVerifier.create(providerFailure.complete(REQUEST))
                .expectErrorSatisfies(failure -> {
                    final ChatProviderException safe = assertInstanceOf(
                            ChatProviderException.class, failure);
                    assertNotSame(contaminatedProvider, safe);
                    assertNull(safe.getCause());
                    assertEquals(0, safe.getSuppressed().length);
                    assertEquals("redacted-provider", safe.provider());
                })
                .verify();
    }

    @Test
    void test_AC3294_3_telemetryCallbackFailureDoesNotAlterCallerSignal() {
        final GovernedChatModel governed = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.just(response("safe response")), Flux.never()),
                new DefaultChatRedactor(), event -> {
                    throw new IllegalStateException("telemetry unavailable");
                });

        StepVerifier.create(governed.complete(REQUEST))
                .expectNextMatches(value -> value.message().content().equals("safe response"))
                .verifyComplete();
    }

    @Test
    void test_AC3294_3_secretLikeTelemetryDimensionsNeverReachGenericSink() {
        final List<ChatTelemetryEvent> events = new ArrayList<>();
        for (String secret : List.of("sk-secret-never-emit", "eyJabcd.abcdefgh.ijklmnop")) {
            final ChatModel secretCapabilities = new ChatModel() {
                @Override
                public ChatModelCapabilities capabilities() {
                    return new ChatModelCapabilities(secret, secret,
                            Set.of(ChatCapability.COMPLETION));
                }

                @Override
                public Mono<ChatResponse> complete(final ChatRequest request) {
                    return Mono.just(response("safe response"));
                }

                @Override
                public Flux<ChatChunk> stream(final ChatRequest request) {
                    return Flux.never();
                }
            };
            final GovernedChatModel governed = new GovernedChatModel(secretCapabilities,
                    new DefaultChatRedactor(), events::add);

            StepVerifier.create(governed.complete(REQUEST))
                    .expectNextCount(1)
                    .verifyComplete();

            assertEquals(1, events.size());
            assertEquals("other", events.get(0).provider());
            assertEquals("other", events.get(0).model());
            assertFalse(events.get(0).toString().contains(secret));
            assertThrows(IllegalArgumentException.class, () -> new GovernedChatModel(
                    secretCapabilities, new DefaultChatRedactor(), events::add,
                    Set.of(secret), Set.of(secret)));
            events.clear();
        }
        assertThrows(IllegalArgumentException.class, () -> new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), Flux.never()),
                new DefaultChatRedactor(), events::add,
                Set.of("other"), Set.of()));
    }

    @Test
    void test_AC3294_2_emptyAndTruncatedStreamsFailClosed() {
        final GovernedChatModel empty = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), Flux.empty()),
                new DefaultChatRedactor(), ChatTelemetry.NOOP);
        StepVerifier.create(empty.stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();

        final GovernedChatModel truncated = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(),
                        Flux.just(chunk(0, "visible jane@", false))),
                new DefaultChatRedactor(), ChatTelemetry.NOOP);
        StepVerifier.create(truncated.stream(REQUEST))
                .assertNext(value -> assertEquals("visible ", value.content()))
                .expectError(ChatRedactionException.class)
                .verify();
    }

    @Test
    void test_AC3294_3_streamStateIsDisposedOnceOnEveryTerminalPath() {
        final AtomicInteger providerError = new AtomicInteger();
        StepVerifier.create(disposalGoverned(Flux.concat(
                        Flux.just(chunk(0, "alice@", false)),
                        Flux.error(new IllegalStateException("provider"))),
                        false, providerError).stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();
        assertEquals(1, providerError.get());

        final AtomicInteger redactorError = new AtomicInteger();
        StepVerifier.create(disposalGoverned(Flux.just(chunk(0, "safe", true)),
                        true, redactorError).stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();
        assertEquals(1, redactorError.get());

        final AtomicInteger truncated = new AtomicInteger();
        StepVerifier.create(disposalGoverned(Flux.just(chunk(0, "alice@", false)),
                        false, truncated).stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();
        assertEquals(1, truncated.get());

        final AtomicInteger normalTerminal = new AtomicInteger();
        StepVerifier.create(disposalGoverned(Flux.just(chunk(0, "safe", true)),
                        false, normalTerminal).stream(REQUEST))
                .expectNextCount(1)
                .verifyComplete();
        assertEquals(1, normalTerminal.get());

        final AtomicInteger downstreamCancellation = new AtomicInteger();
        StepVerifier.create(disposalGoverned(Flux.concat(
                        Flux.just(chunk(0, "alice@", false)), Flux.never()), false,
                        downstreamCancellation).stream(REQUEST))
                .thenCancel()
                .verify();
        assertEquals(1, downstreamCancellation.get());
    }

    @Test
    void test_AC3294_2_streamRejectsChunkFromDifferentRequestBeforeRedaction() {
        final AtomicBoolean redactorInvoked = new AtomicBoolean();
        final ChatRedactor tracking = new ForwardingRedactor() {
            @Override
            public ChatStreamRedactor newStreamRedactor() {
                final ChatStreamRedactor stream = super.newStreamRedactor();
                return new ChatStreamRedactor() {
                    @Override
                    public List<ChatChunk> redact(final ChatChunk chunk) {
                        redactorInvoked.set(true);
                        return stream.redact(chunk);
                    }

                    @Override
                    public List<ChatChunk> complete() {
                        return stream.complete();
                    }

                    @Override
                    public void cancel() {
                        stream.cancel();
                    }
                };
            }
        };
        final ChatChunk foreign = new ChatChunk("different-request", 0, "safe",
                Optional.of(FinishReason.STOP), Optional.empty(), Map.of());
        final GovernedChatModel governed = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), Flux.just(foreign)),
                tracking, ChatTelemetry.NOOP);

        StepVerifier.create(governed.stream(REQUEST))
                .expectError(ChatRedactionException.class)
                .verify();

        assertFalse(redactorInvoked.get());
    }

    @Test
    void test_AC3294_3_terminalChunkStopsUpstreamAndFlushesOnce() {
        final AtomicBoolean extraSubscribed = new AtomicBoolean();
        final Flux<ChatChunk> provider = Flux.concat(
                Flux.just(chunk(0, "jane@example.com", true)),
                Flux.defer(() -> {
                    extraSubscribed.set(true);
                    return Flux.just(chunk(1, "raw-secret", true));
                }));
        final GovernedChatModel governed = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), provider),
                new DefaultChatRedactor(), ChatTelemetry.NOOP);

        StepVerifier.create(governed.stream(REQUEST))
                .assertNext(value -> assertEquals("[REDACTED_EMAIL]", value.content()))
                .verifyComplete();

        assertFalse(extraSubscribed.get());
    }

    @Test
    void test_AC3294_3_streamRequestsAtMostOneProviderChunkAtATime() {
        final List<Long> requests = new ArrayList<>();
        final Flux<ChatChunk> provider = Flux.just(
                chunk(0, "one safe ", false),
                chunk(1, "two safe ", false),
                chunk(2, "done", true)).doOnRequest(requests::add);
        final GovernedChatModel governed = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), provider),
                new DefaultChatRedactor(), ChatTelemetry.NOOP);

        StepVerifier.create(governed.stream(REQUEST), 0)
                .then(() -> assertTrue(requests.stream().allMatch(amount -> amount == 1)))
                .thenRequest(1)
                .expectNextCount(1)
                .thenRequest(1)
                .expectNextCount(1)
                .thenRequest(1)
                .expectNextCount(1)
                .verifyComplete();

        assertFalse(requests.isEmpty());
        assertTrue(requests.stream().allMatch(amount -> amount == 1), requests.toString());
    }

    @Test
    void test_AC3294_2_retainedPrefixThenAsyncErrorReleasesNoSensitiveFragment() {
        final ChatRedactionException contaminated = new ChatRedactionException();
        contaminated.addSuppressed(new IllegalStateException("jane@example.com"));
        final ChatRedactor passThroughFailure = new ForwardingRedactor() {
            @Override public RuntimeException redactFailure(final Throwable failure) {
                return (RuntimeException) failure;
            }
        };
        final GovernedChatModel governed = new GovernedChatModel(
                model(new AtomicReference<>(), Mono.never(), Flux.concat(
                        Flux.just(chunk(0, "visible jane@", false)),
                        Flux.error(contaminated))), passThroughFailure, ChatTelemetry.NOOP);

        StepVerifier.create(governed.stream(REQUEST))
                .assertNext(value -> {
                    assertEquals("visible ", value.content());
                    assertFalse(value.content().contains("jane@"));
                })
                .expectErrorSatisfies(failure -> {
                    assertInstanceOf(ChatRedactionException.class, failure);
                    assertNotSame(contaminated, failure);
                    assertNull(failure.getCause());
                    assertEquals(0, failure.getSuppressed().length);
                })
                .verify();
    }

    @Test
    void test_AC3294_3_completeAndErrorInterceptorsKeepRequiredOrder() {
        final List<String> completeOrder = new ArrayList<>();
        final ChatRedactor completeRedactor = orderedRedactor(completeOrder);
        final ChatModel completeDelegate = orderedModel(completeOrder, Mono.just(response(PII)));
        final GovernedChatModel complete = new GovernedChatModel(completeDelegate,
                completeRedactor, ChatTelemetry.NOOP);
        StepVerifier.create(complete.complete(REQUEST)).expectNextCount(1).verifyComplete();
        assertEquals(List.of("request", "provider", "response"), completeOrder);

        final List<String> asyncOrder = new ArrayList<>();
        final GovernedChatModel async = new GovernedChatModel(orderedModel(asyncOrder,
                Mono.error(new IllegalStateException("raw-secret"))),
                orderedRedactor(asyncOrder), ChatTelemetry.NOOP);
        StepVerifier.create(async.complete(REQUEST)).expectError(ChatRedactionException.class).verify();
        assertEquals(List.of("request", "provider", "failure"), asyncOrder);

        final List<String> syncOrder = new ArrayList<>();
        final ChatModel syncDelegate = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return CAPABILITIES;
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                syncOrder.add("provider");
                throw new IllegalStateException("raw-secret");
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.never();
            }
        };
        final GovernedChatModel sync = new GovernedChatModel(syncDelegate,
                orderedRedactor(syncOrder), ChatTelemetry.NOOP);
        StepVerifier.create(sync.complete(REQUEST)).expectError(ChatRedactionException.class).verify();
        assertEquals(List.of("request", "provider", "failure"), syncOrder);

        final List<String> terminalOrder = new ArrayList<>();
        final ChatRedactor terminalRedactor = new ForwardingRedactor() {
            @Override
            public ChatRequest redactRequest(final ChatRequest request) {
                terminalOrder.add("request");
                return super.redactRequest(request);
            }

            @Override
            public ChatStreamRedactor newStreamRedactor() {
                final ChatStreamRedactor stream = super.newStreamRedactor();
                return new ChatStreamRedactor() {
                    @Override
                    public List<ChatChunk> redact(final ChatChunk chunk) {
                        terminalOrder.add("terminal-redact");
                        return stream.redact(chunk);
                    }

                    @Override
                    public List<ChatChunk> complete() {
                        terminalOrder.add("terminal-flush");
                        return stream.complete();
                    }

                    @Override
                    public void cancel() {
                        stream.cancel();
                    }
                };
            }
        };
        final ChatModel terminalDelegate = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return CAPABILITIES;
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return Mono.never();
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                terminalOrder.add("provider");
                return Flux.just(chunk(0, "safe terminal", true));
            }
        };
        final GovernedChatModel terminal = new GovernedChatModel(terminalDelegate,
                terminalRedactor, ChatTelemetry.NOOP);
        StepVerifier.create(terminal.stream(REQUEST)).expectNextCount(1).verifyComplete();
        assertEquals(List.of("request", "provider", "terminal-redact", "terminal-flush"),
                terminalOrder);
    }

    private static void assertEverySplitIsSafe(final String sensitive,
                                               final String expectedReplacement,
                                               final String... unsafeFragments)
    {
        for (int split = 1; split < sensitive.length(); split++) {
            final List<ChatChunk> chunks = List.of(
                    chunk(0, "prefix " + sensitive.substring(0, split), false),
                    chunk(1, sensitive.substring(split) + " suffix", true));
            final GovernedChatModel governed = new GovernedChatModel(
                    model(new AtomicReference<>(), Mono.never(), Flux.fromIterable(chunks)),
                    new DefaultChatRedactor(), ChatTelemetry.NOOP);
            final AtomicReference<List<ChatChunk>> observed = new AtomicReference<>();

            StepVerifier.create(governed.stream(REQUEST).collectList())
                    .assertNext(observed::set)
                    .verifyComplete();

            final String content = observed.get().stream().map(ChatChunk::content)
                    .collect(Collectors.joining());
            observed.get().forEach(chunk -> assertEmissionSafe(chunk.content(), sensitive,
                    unsafeFragments));
            assertTrue(content.contains("prefix "), "split=" + split + " content=" + content);
            assertTrue(content.contains(" suffix"), "split=" + split + " content=" + content);
            assertTrue(content.contains(expectedReplacement),
                    "split=" + split + " content=" + content);
            assertFalse(content.contains(sensitive), "split=" + split + " content=" + content);
        }
    }

    private static void assertEveryThreeWaySplitIsSafe(final String sensitive,
                                                       final String expectedReplacement,
                                                       final String... unsafeFragments)
    {
        for (int first = 1; first < sensitive.length() - 1; first++) {
            for (int second = first + 1; second < sensitive.length(); second++) {
                final List<ChatChunk> chunks = List.of(
                        chunk(0, "prefix " + sensitive.substring(0, first), false),
                        chunk(1, sensitive.substring(first, second), false),
                        chunk(2, sensitive.substring(second) + " suffix", true));
                final GovernedChatModel governed = new GovernedChatModel(
                        model(new AtomicReference<>(), Mono.never(), Flux.fromIterable(chunks)),
                        new DefaultChatRedactor(), ChatTelemetry.NOOP);
                final AtomicReference<List<ChatChunk>> observed = new AtomicReference<>();

                StepVerifier.create(governed.stream(REQUEST).collectList())
                        .assertNext(observed::set)
                        .verifyComplete();

                final String content = observed.get().stream().map(ChatChunk::content)
                        .collect(Collectors.joining());
                observed.get().forEach(chunk -> assertEmissionSafe(chunk.content(), sensitive,
                        unsafeFragments));
                assertTrue(content.contains(expectedReplacement),
                        "first=" + first + " second=" + second + " content=" + content);
                assertFalse(content.contains(sensitive),
                        "first=" + first + " second=" + second + " content=" + content);
            }
        }
    }

    private static void assertEmissionSafe(final String content, final String sensitive,
                                           final String... unsafeFragments)
    {
        assertFalse(content.contains(sensitive), "unsafe emission=" + content);
        for (String fragment : unsafeFragments) {
            assertFalse(content.contains(fragment), "unsafe fragment emission=" + content);
        }
    }

    private static GovernedChatModel disposalGoverned(final Flux<ChatChunk> chunks,
                                                       final boolean failOnRedact,
                                                       final AtomicInteger disposals)
    {
        final ChatRedactor tracking = new ForwardingRedactor() {
            @Override
            public ChatStreamRedactor newStreamRedactor() {
                final ChatStreamRedactor stream = super.newStreamRedactor();
                return new ChatStreamRedactor() {
                    @Override
                    public List<ChatChunk> redact(final ChatChunk chunk) {
                        if (failOnRedact) {
                            throw new IllegalStateException("redactor");
                        }
                        return stream.redact(chunk);
                    }

                    @Override
                    public List<ChatChunk> complete() {
                        return stream.complete();
                    }

                    @Override
                    public void cancel() {
                        disposals.incrementAndGet();
                        stream.cancel();
                    }
                };
            }
        };
        return new GovernedChatModel(model(new AtomicReference<>(), Mono.never(), chunks),
                tracking, ChatTelemetry.NOOP);
    }

    private static class ForwardingRedactor implements ChatRedactor {
        private final DefaultChatRedactor delegate = new DefaultChatRedactor();

        @Override public ChatRequest redactRequest(final ChatRequest request) {
            return delegate.redactRequest(request);
        }

        @Override public ChatResponse redactResponse(final ChatResponse response) {
            return delegate.redactResponse(response);
        }

        @Override public ChatChunk redactChunk(final ChatChunk chunk) {
            return delegate.redactChunk(chunk);
        }

        @Override public RuntimeException redactFailure(final Throwable failure) {
            return delegate.redactFailure(failure);
        }

        @Override public ChatStreamRedactor newStreamRedactor() {
            return delegate.newStreamRedactor();
        }
    }

    private static ChatRedactor orderedRedactor(final List<String> order) {
        return new ForwardingRedactor() {
            @Override public ChatRequest redactRequest(final ChatRequest request) {
                order.add("request");
                return super.redactRequest(request);
            }

            @Override public ChatResponse redactResponse(final ChatResponse response) {
                order.add("response");
                return super.redactResponse(response);
            }

            @Override public RuntimeException redactFailure(final Throwable failure) {
                order.add("failure");
                return super.redactFailure(failure);
            }
        };
    }

    private static ChatModel orderedModel(final List<String> order,
                                          final Mono<ChatResponse> completion)
    {
        return new ChatModel() {
            @Override public ChatModelCapabilities capabilities() { return CAPABILITIES; }

            @Override public Mono<ChatResponse> complete(final ChatRequest request) {
                order.add("provider");
                return completion;
            }

            @Override public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.never();
            }
        };
    }

    private static ChatModel model(final AtomicReference<ChatRequest> observed,
                                   final Mono<ChatResponse> completion,
                                   final Flux<ChatChunk> chunks)
    {
        return new ChatModel() {
            @Override public ChatModelCapabilities capabilities() { return CAPABILITIES; }

            @Override public Mono<ChatResponse> complete(final ChatRequest request) {
                observed.set(request);
                return completion;
            }

            @Override public Flux<ChatChunk> stream(final ChatRequest request) {
                observed.set(request);
                return chunks;
            }
        };
    }

    private static ChatResponse response(final String content) {
        return new ChatResponse("request-1",
                new ChatMessage(ChatRole.ASSISTANT, content, Map.of()), FinishReason.STOP,
                new TokenUsage(2, 3), Map.of());
    }

    private static ChatChunk chunk(final long sequence, final String content,
                                   final boolean terminal)
    {
        return new ChatChunk("request-1", sequence, content,
                terminal ? Optional.of(FinishReason.STOP) : Optional.empty(),
                terminal ? Optional.of(new TokenUsage(2, 3)) : Optional.empty(), Map.of());
    }

    private static void assertSafe(final String content) {
        assertRedactedPii(content);
        assertTrue(content.contains("safe words"));
    }

    private static void assertRedactedPii(final String content) {
        assertTrue(content.contains("[REDACTED_EMAIL]"));
        assertTrue(content.contains("[REDACTED_PHONE]"));
        assertFalse(content.contains("jane@example.com"));
        assertFalse(content.contains("416-555-0199"));
    }
}
