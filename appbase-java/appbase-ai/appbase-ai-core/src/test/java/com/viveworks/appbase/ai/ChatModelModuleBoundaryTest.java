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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Spec AC1 / N01's module-boundary requirement: {@code appbase-ai-core} depends on no provider SDK,
 * and its public {@link ChatModel} SPI exposes no blocking signature. Mutate either rule and the
 * corresponding test here must turn red.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class ChatModelModuleBoundaryTest {

    /**
     * Case-insensitive substrings that would identify a provider SDK/wire-format dependency. Confined
     * to leaf modules (appbase-ai-openai, appbase-ai-anthropic); core must never declare one.
     */
    private static final List<String> FORBIDDEN_DEPENDENCY_SUBSTRINGS =
            List.of("openai", "anthropic", "theokanning", "azure-ai", "bedrock");

    @Test
    void coreDeclaresNoProviderSdkDependency() {
        final Path pom = modulePom();
        final Element project = parse(pom);
        final Set<String> offending = new TreeSet<>();
        final NodeList dependencies = project.getElementsByTagName("dependency");
        for (int i = 0; i < dependencies.getLength(); i++) {
            final Element dependency = (Element) dependencies.item(i);
            final String groupId = directChildText(dependency, "groupId");
            final String artifactId = directChildText(dependency, "artifactId");
            final String combined =
                    ((groupId == null ? "" : groupId) + ":" + (artifactId == null ? "" : artifactId))
                            .toLowerCase(Locale.ROOT);
            for (final String forbidden : FORBIDDEN_DEPENDENCY_SUBSTRINGS) {
                if (combined.contains(forbidden)) {
                    offending.add(groupId + ":" + artifactId);
                }
            }
        }
        Assertions.assertTrue(
                offending.isEmpty(),
                "appbase-ai-core/pom.xml declares a provider-SDK-shaped dependency, which belongs only "
                        + "in a leaf module: " + offending);
    }

    @Test
    void chatModelExposesNoBlockingMethod() {
        final List<String> blocking = new ArrayList<>();
        for (final Method method : ChatModel.class.getMethods()) {
            if (method.getDeclaringClass() != ChatModel.class) {
                continue;
            }
            final Class<?> returnType = method.getReturnType();
            final boolean reactiveOrMetadata =
                    returnType.equals(Mono.class) || returnType.equals(Flux.class)
                            || returnType.equals(ChatModelCapabilities.class);
            if (!reactiveOrMetadata) {
                blocking.add(method.getName() + " -> " + returnType.getName());
            }
            for (final Class<?> declaredException : method.getExceptionTypes()) {
                if (RuntimeException.class.isAssignableFrom(declaredException)) {
                    continue;
                }
                blocking.add(method.getName() + " declares a checked exception: " + declaredException);
            }
        }
        Assertions.assertTrue(
                blocking.isEmpty(),
                "ChatModel exposes a non-reactive public method (a blocking-style signature leaked into "
                        + "the SPI): " + blocking);
    }

    @Test
    void chatModelHasNoDefaultOrStaticMethodHidingABlockingPath() {
        for (final Method method : ChatModel.class.getDeclaredMethods()) {
            Assertions.assertFalse(
                    method.isDefault(),
                    "ChatModel must not grow a default method; every behavior belongs to an "
                            + "implementation, never a mixed-in blocking shortcut: " + method);
        }
    }

    // --- helpers -------------------------------------------------------------------------------------

    /** The {@code pom.xml} of the module this test itself runs from (standard Maven working directory). */
    private static Path modulePom() {
        final Path pom = Path.of("pom.xml").toAbsolutePath();
        Assertions.assertTrue(Files.isRegularFile(pom), "expected a module pom.xml at " + pom);
        return pom;
    }

    private static Element directChild(final Element parent, final String tag) {
        final NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            final Node n = children.item(i);
            if (n.getNodeType() == Node.ELEMENT_NODE && tag.equals(n.getNodeName())) {
                return (Element) n;
            }
        }
        return null;
    }

    private static String directChildText(final Element parent, final String tag) {
        final Element child = directChild(parent, tag);
        return child == null ? null : child.getTextContent().trim();
    }

    private static Element parse(final Path pom) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            // Harden against XXE (CWE-611): this POM is trusted, but the parser is not given the
            // chance to resolve a DOCTYPE or any external entity regardless of what it is fed.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            final DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(pom.toFile()).getDocumentElement();
        } catch (final IOException ioException) {
            throw new UncheckedIOException("failed to parse " + pom, ioException);
        } catch (final Exception exception) {
            throw new IllegalStateException("failed to parse " + pom, exception);
        }
    }
}
