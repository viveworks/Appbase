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

package com.viveworks.appbase.ai.blocking;

import com.viveworks.appbase.ai.ChatCapability;
import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import com.viveworks.appbase.ai.blocking.testing.BlockingChatModelConformance;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockingChatModelApiTest {

    private static final ChatRequest REQUEST = new ChatRequest("request-1", "model-1",
            List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());

    @Test
    void publicApiUsesOnlyBlockingReturnTypes() throws NoSuchMethodException {
        final Method complete = BlockingChatModel.class.getMethod("complete", ChatRequest.class);
        final Method stream = BlockingChatModel.class.getMethod("stream", ChatRequest.class);

        assertEquals(ChatResponse.class, complete.getReturnType());
        assertEquals(Stream.class, stream.getReturnType());
        for (Method method : BlockingChatModel.class.getMethods()) {
            assertFalse(method.getReturnType().getName().startsWith("reactor."),
                    "no reactive return type may leak through the blocking surface: " + method);
            for (Class<?> parameterType : method.getParameterTypes()) {
                assertFalse(parameterType.getName().startsWith("reactor."),
                        "no reactive parameter type may leak through the blocking surface: " + method);
            }
        }
    }

    @Test
    void sharedConformanceFixtureCoversBlockingContract() {
        BlockingChatModelConformance.verify(new Scenarios(), REQUEST);
    }

    @Test
    void blockingCorePomUsesOnlyNeutralDependencies() throws Exception {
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
                "provider-neutral blocking core must match the full dependency-coordinate allowlist");
        for (DependencyCoordinate coordinate : actual) {
            assertFalse(coordinate.artifactId().contains("reactor"),
                    "the blocking module's own declared pom dependencies must never pull in Reactor");
        }
    }

    /**
     * The literal-pom check above only proves this module's own direct dependency entries don't
     * name Reactor; it would stay green even if a direct dependency transitively pulled Reactor
     * back in. This test instead inspects the module's actual resolved runtime classpath -- the
     * classloader that loaded this test class itself, built by Surefire from Maven's resolved
     * dependency graph -- and proves no Reactor class is reachable from it at all.
     */
    @Test
    void resolvedRuntimeClasspathNeverContainsReactor() {
        final List<String> reactiveTypes = List.of(
                "reactor.core.publisher.Mono",
                "reactor.core.publisher.Flux",
                "reactor.core.CoreSubscriber",
                "com.viveworks.appbase.ai.ChatModel");
        final ClassLoader classpath = BlockingChatModelApiTest.class.getClassLoader();
        for (String typeName : reactiveTypes) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(typeName, false, classpath),
                    typeName + " must not be resolvable from the blocking module's resolved " +
                            "classpath -- a blocking-only consumer must never receive Reactor " +
                            "or the reactive ChatModel transitively");
        }
    }

    @Test
    void fullCoordinateAllowlistRejectsWrongGroupAndScope() {
        final Set<DependencyCoordinate> wrongGroup = Set.of(
                new DependencyCoordinate("example.invalid", "appbase-ai-core-common", "compile", false,
                        "jar", ""));
        final Set<DependencyCoordinate> wrongScope = Set.of(
                new DependencyCoordinate("com.viveworks.appbase", "appbase-ai-core-common", "test", false,
                        "jar", ""));

        assertFalse(allowedDependencies().equals(wrongGroup));
        assertFalse(allowedDependencies().equals(wrongScope));
    }

    @Test
    void blockingStreamIsAutoCloseableAndReleasesOnEarlyClose() {
        final AtomicBoolean closed = new AtomicBoolean();
        final List<ChatChunk> chunks = List.of(
                new ChatChunk("request-1", 0, "part", Optional.empty(), Optional.empty(), Map.of()),
                new ChatChunk("request-1", 1, "", Optional.of(FinishReason.STOP),
                        Optional.of(new TokenUsage(1, 2)), Map.of()));
        final BlockingChatModel model = model(() -> {
            throw new AssertionError("completion not under test");
        }, () -> chunks.stream().onClose(() -> closed.set(true)));

        try (Stream<ChatChunk> stream = model.stream(REQUEST)) {
            assertTrue(stream.findFirst().isPresent());
        }
        assertTrue(closed.get(), "closing the stream early must reach the transport probe");
    }

    private BlockingChatModel successModel(final ChatResponse response, final List<ChatChunk> chunks) {
        return model(() -> response, chunks::stream);
    }

    private BlockingChatModel model(final java.util.function.Supplier<ChatResponse> completion,
                                    final java.util.function.Supplier<Stream<ChatChunk>> stream)
    {
        return new BlockingChatModel() {
            @Override
            public ChatModelCapabilities capabilities() {
                return capabilitiesValue();
            }

            @Override
            public ChatResponse complete(final ChatRequest request) {
                return completion.get();
            }

            @Override
            public Stream<ChatChunk> stream(final ChatRequest request) {
                return stream.get();
            }
        };
    }

    private final class Scenarios implements BlockingChatModelConformance.ProbeFactory {
        @Override
        public BlockingChatModelConformance.SuccessProbe success() {
            final ChatResponse response = new ChatResponse("request-1",
                    new ChatMessage(ChatRole.ASSISTANT, "done", Map.of()), FinishReason.STOP,
                    new TokenUsage(1, 2), Map.of());
            final List<ChatChunk> chunks = List.of(
                    new ChatChunk("request-1", 0, "part", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 1, "", Optional.of(FinishReason.STOP),
                            Optional.of(new TokenUsage(1, 2)), Map.of()));
            return new BlockingChatModelConformance.SuccessProbe(successModel(response, chunks), response, chunks);
        }

        @Override
        public BlockingChatModelConformance.FailureProbe completionFailure() {
            final ChatProviderException failure = new ChatProviderException("provider",
                    ChatErrorCode.AUTHENTICATION, RetryDirective.nonRetryable());
            return new BlockingChatModelConformance.FailureProbe(model(() -> {
                throw failure;
            }, Stream::empty), failure);
        }

        @Override
        public BlockingChatModelConformance.FailureProbe streamFailure() {
            final ChatProviderException failure = new ChatProviderException("provider",
                    ChatErrorCode.TIMEOUT, RetryDirective.retryableDelayUnknown());
            return new BlockingChatModelConformance.FailureProbe(model(() -> {
                throw new AssertionError("completion not under test");
            }, () -> {
                throw failure;
            }), failure);
        }

        @Override
        public BlockingChatModelConformance.LazyFailureProbe lazyStreamFailure() {
            final AtomicBoolean closed = new AtomicBoolean();
            final AtomicInteger pulls = new AtomicInteger();
            final ChatProviderException failure = new ChatProviderException("provider",
                    ChatErrorCode.TIMEOUT, RetryDirective.retryableDelayUnknown());
            final BlockingChatModel model = model(() -> {
                throw new AssertionError("completion not under test");
            }, () -> Stream.generate(() -> {
                if (pulls.getAndIncrement() == 0) {
                    return new ChatChunk("request-1", 0, "part", Optional.empty(), Optional.empty(),
                            Map.of());
                }
                throw failure;
            }).onClose(() -> closed.set(true)));
            return new BlockingChatModelConformance.LazyFailureProbe(model, failure, closed::get);
        }

        @Override
        public BlockingChatModelConformance.ClosureProbe closure() {
            final AtomicBoolean streamClosed = new AtomicBoolean();
            final List<ChatChunk> chunks = new ArrayList<>(List.of(
                    new ChatChunk("request-1", 0, "chunk-0", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 1, "chunk-1", Optional.empty(), Optional.empty(), Map.of()),
                    new ChatChunk("request-1", 2, "chunk-2", Optional.empty(), Optional.empty(), Map.of())));
            final BlockingChatModel model = model(() -> {
                throw new AssertionError("completion not under test");
            }, () -> chunks.stream().onClose(() -> streamClosed.set(true)));
            return new BlockingChatModelConformance.ClosureProbe(model, streamClosed::get);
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
                        false, "jar", ""));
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
