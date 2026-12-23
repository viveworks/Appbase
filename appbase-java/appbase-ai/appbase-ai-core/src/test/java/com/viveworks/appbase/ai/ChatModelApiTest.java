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

package com.viveworks.appbase.ai;

import com.viveworks.appbase.ai.testing.ChatModelConformance;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatModelApiTest {

    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            java.util.List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void publicApiUsesOnlyReactiveReturnTypes() throws NoSuchMethodException {
        final Method complete = ChatModel.class.getMethod("complete", ChatRequest.class);
        final Method stream = ChatModel.class.getMethod("stream", ChatRequest.class);

        assertEquals(Mono.class, complete.getReturnType());
        assertEquals(Flux.class, stream.getReturnType());
        for (Method method : ChatModel.class.getMethods()) {
            assertFalse(method.getReturnType().getName().startsWith("java.util.concurrent"));
        }
    }

    @Test
    void sharedConformanceFixtureCoversReactiveContract() {
        ChatModelConformance.verify(new Scenarios(), REQUEST);
    }

    @Test
    void corePomUsesOnlyNeutralDependencies() throws Exception {
        final Path pom = Path.of(System.getProperty("basedir"), "pom.xml");
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        final NodeList dependencies;
        try (InputStream input = Files.newInputStream(pom)) {
            dependencies = factory.newDocumentBuilder().parse(input)
                    .getElementsByTagName("dependency");
        }

        final Set<DependencyCoordinate> actual = new java.util.HashSet<>();
        for (int index = 0; index < dependencies.getLength(); index++) {
            final Element dependency = (Element) dependencies.item(index);
            actual.add(coordinate(dependency));
        }
        assertEquals(allowedDependencies(), actual,
                "provider-neutral core must match the full dependency-coordinate allowlist");
    }

    @Test
    void fullCoordinateAllowlistRejectsWrongGroupAndScope() {
        final Set<DependencyCoordinate> wrongGroup = Set.of(
                new DependencyCoordinate("example.invalid", "reactor-core", "compile", false,
                        "jar", ""),
                new DependencyCoordinate("io.projectreactor", "reactor-test", "test", false,
                        "jar", ""));
        final Set<DependencyCoordinate> wrongScope = Set.of(
                new DependencyCoordinate("io.projectreactor", "reactor-core", "runtime", false,
                        "jar", ""),
                new DependencyCoordinate("io.projectreactor", "reactor-test", "test", false,
                        "jar", ""));

        assertFalse(allowedDependencies().equals(wrongGroup));
        assertFalse(allowedDependencies().equals(wrongScope));
    }

    @Test
    void retryDirectiveBoundsDelayMessageAndRenderedState() {
        final RetryDirective delayed = RetryDirective.retryableAfter(Duration.ofSeconds(5));
        final ChatProviderException failure = new ChatProviderException("provider",
                ChatErrorCode.THROTTLED, delayed);

        assertTrue(failure.retryable());
        assertEquals(Duration.ofSeconds(5), failure.retryDirective().delay().orElseThrow());
        assertFalse(failure.toString().contains("provider"));
        assertEquals("chat provider failure: THROTTLED", failure.getMessage());
        assertThrows(ChatValidationException.class,
                () -> RetryDirective.retryableAfter(Duration.ofSeconds(-1)));
        assertThrows(ChatValidationException.class,
                () -> RetryDirective.retryableAfter(Duration.ofNanos(-1)));
        assertThrows(ChatValidationException.class,
                () -> RetryDirective.retryableAfter(RetryDirective.MAX_DELAY.plusSeconds(1)));
        assertThrows(ChatValidationException.class,
                () -> RetryDirective.retryableAfter(RetryDirective.MAX_DELAY.plusNanos(1)));
        assertThrows(ChatValidationException.class,
                () -> new ChatProviderException("provider", null,
                        RetryDirective.nonRetryable()));
    }

    @Test
    void providerFailureRoundTripsWithoutRawProviderDetail() throws Exception {
        final ChatProviderException original = new ChatProviderException("provider",
                ChatErrorCode.PROVIDER_UNAVAILABLE, RetryDirective.retryableAfter(Duration.ofMillis(5)));
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(original);
        }
        final ChatProviderException restored;
        try (ObjectInputStream input = new ObjectInputStream(
                new ByteArrayInputStream(bytes.toByteArray())))
        {
            restored = (ChatProviderException) input.readObject();
        }
        assertEquals(original.errorCode(), restored.errorCode());
        assertEquals(original.retryDirective(), restored.retryDirective());
        assertEquals(original.getMessage(), restored.getMessage());
    }

    private ChatModelConformance.CancellationProbe newCancellationProbe() {
        final AtomicBoolean completionCancelled = new AtomicBoolean();
        final AtomicBoolean streamCancelled = new AtomicBoolean();
        final ChatModel model = new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return Mono.<ChatResponse>never()
                        .doOnCancel(() -> completionCancelled.set(true));
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return Flux.range(0, 3)
                        .map(index -> new ChatChunk(request.requestId(), index, "chunk-" + index,
                                Optional.empty(), Optional.empty(), Map.of()))
                        .doOnCancel(() -> streamCancelled.set(true));
            }
        };
        return new ChatModelConformance.CancellationProbe(model, completionCancelled::get,
                streamCancelled::get);
    }

    private ChatModel successModel(final ChatResponse response,
                                   final java.util.List<ChatChunk> chunks)
    {
        return model(Mono.just(response), Flux.fromIterable(chunks));
    }

    private ChatModel model(final Mono<ChatResponse> completion, final Flux<ChatChunk> stream) {
        return new ChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }

            @Override
            public Mono<ChatResponse> complete(final ChatRequest request) {
                return completion;
            }

            @Override
            public Flux<ChatChunk> stream(final ChatRequest request) {
                return stream;
            }
        };
    }

    private final class Scenarios implements ChatModelConformance.ProbeFactory {
        @Override
        public ChatModelConformance.SuccessProbe success() {
            final ChatResponse response = new ChatResponse("request-1",
                    new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()), FinishReason.STOP,
                    new TokenUsage(1, 2), Map.of());
            final java.util.List<ChatChunk> chunks = java.util.List.of(
                    new ChatChunk("request-1", 0, "part", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 1, "", Optional.of(FinishReason.STOP),
                            Optional.of(new TokenUsage(1, 2)), Map.of()));
            return new ChatModelConformance.SuccessProbe(successModel(response, chunks), response, chunks);
        }

        @Override
        public ChatModelConformance.FailureProbe completionFailure() {
            final ChatProviderException failure = new ChatProviderException("provider",
                    ChatErrorCode.AUTHENTICATION, RetryDirective.nonRetryable());
            return new ChatModelConformance.FailureProbe(model(Mono.error(failure), Flux.never()), failure);
        }

        @Override
        public ChatModelConformance.FailureProbe streamFailure() {
            final ChatProviderException failure = new ChatProviderException("provider",
                    ChatErrorCode.TIMEOUT, RetryDirective.retryableDelayUnknown());
            return new ChatModelConformance.FailureProbe(model(Mono.never(), Flux.error(failure)), failure);
        }

        @Override
        public ChatModelConformance.CancellationProbe cancellation() {
            return newCancellationProbe();
        }
    }

    private ChatModelCapabilities capabilitiesValue() {
        return new ChatModelCapabilities("test", "model-1",
                Set.of(ChatCapability.COMPLETION, ChatCapability.STREAMING));
    }

    private Set<DependencyCoordinate> allowedDependencies() {
        return Set.of(
                new DependencyCoordinate("com.viveworks.appbase", "appbase-client-core", "compile",
                        false, "jar", ""),
                new DependencyCoordinate("com.viveworks.appbase", "appbase-ai-core-common", "compile",
                        false, "jar", ""),
                new DependencyCoordinate("io.projectreactor", "reactor-core", "compile", false,
                        "jar", ""),
                new DependencyCoordinate("io.projectreactor", "reactor-test", "test", false,
                        "jar", ""));
    }

    private DependencyCoordinate coordinate(final Element dependency) {
        return new DependencyCoordinate(text(dependency, "groupId", ""),
                text(dependency, "artifactId", ""), text(dependency, "scope", "compile"),
                Boolean.parseBoolean(text(dependency, "optional", "false")),
                text(dependency, "type", "jar"), text(dependency, "classifier", ""));
    }

    private String text(final Element element, final String name, final String defaultValue) {
        final NodeList nodes = element.getElementsByTagName(name);
        return nodes.getLength() == 0 ? defaultValue : nodes.item(0).getTextContent().trim();
    }

    private record DependencyCoordinate(String groupId, String artifactId, String scope,
                                        boolean optional, String type, String classifier)
    {
    }
}
