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

package com.viveworks.appbase.client.cloud.core.convention;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * P01-E03 N05 (Appbase Multi-cloud AI Model Serving, Spec AC3): "run final dependency analysis
 * across every leaf." {@code appbase-ai}'s own
 * {@code com.viveworks.appbase.ai.cloud.convention.CloudBoundaryDependencyConventionTest}
 * intentionally never scans a Cloud leaf -- its own javadoc records that leaves "legitimately
 * depend on these groupIds one layer down" (raw provider SDK service clients). This test is that
 * missing one layer down: it still forbids a leaf constructing its own credentials or adding a
 * leaf-owned retry library (the two concerns {@code AiCloudClientScope}/{@code CloudRetrySpecs}
 * exist to centralize), but, unlike the {@code appbase-ai}-level check, it never forbids the raw
 * provider SDK service-client namespace itself (e.g. {@code software.amazon.awssdk.services.},
 * {@code com.google.genai.}) or that SDK as a Maven dependency -- a leaf needs both to exist at
 * all.
 *
 * <p>Scoped to exactly the three known N02-N04 ChatModel leaves (Bedrock, Vertex AI, Azure
 * OpenAI), not their provider-family parent directories, which also hold unrelated siblings
 * (e.g. {@code appbase-client-cloud-aws-httpclient}, whose entire purpose is the raw HTTP-client
 * construction this check forbids for an AI leaf, and {@code appbase-client-cloud-aws-s3}, an
 * unrelated storage client) that must not be scanned by, or satisfy, an AI-leaf-specific rule.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudLeafDependencyConventionTest {

    private static final List<String> LEAF_RELATIVE_PATHS = List.of(
            "appbase-client-cloud-aws/appbase-client-cloud-aws-bedrock",
            "appbase-client-cloud-gcp/appbase-client-cloud-gcp-vertexai",
            "appbase-client-cloud-azure/appbase-client-cloud-azure-openai");

    /**
     * Forbidden source-reference prefixes for a Cloud AI leaf: provider credential-provider
     * chains, raw HTTP-client/pipeline construction (a leaf must obtain its client only through
     * the injected {@code AiCloudClientScope}/{@code CloudClientFactory}), and the two retry
     * libraries this codebase has never used (the shared mechanism is
     * {@code CloudRetrySpecs.backoffWithClassification}). Matched anywhere in a file's text, not
     * just on an import line, for the same reason
     * {@code CloudBoundaryDependencyConventionTest} matches anywhere: a fully qualified reference
     * carries the same prefix even with no import statement at all.
     */
    private static final SortedMap<String, String> FORBIDDEN_SOURCE_PREFIXES = new TreeMap<>(Map.ofEntries(
            Map.entry("software.amazon.awssdk.auth.credentials.",
                    "AWS credential-provider chain -- use the injected AiCloudClientScope"),
            Map.entry("software.amazon.awssdk.http.",
                    "raw AWS SDK HTTP client construction -- use appbase-client-cloud-aws-httpclient"),
            Map.entry("com.google.auth.",
                    "GCP credential chain -- use the injected AiCloudClientScope"),
            Map.entry("com.google.api.client.http.",
                    "raw GCP HTTP client construction -- use the injected AiCloudClientScope"),
            Map.entry("com.azure.identity.",
                    "Azure credential chain -- use the injected AiCloudClientScope"),
            Map.entry("com.azure.core.http.",
                    "raw Azure HTTP pipeline/client construction -- use the injected AiCloudClientScope"),
            Map.entry("dev.failsafe.",
                    "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification"),
            Map.entry("io.github.resilience4j.",
                    "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification")));

    /**
     * Forbidden Maven dependency {@code groupId}s for a Cloud AI leaf's own POM. Deliberately
     * narrow compared to {@code CloudBoundaryDependencyConventionTest}'s equivalent: a leaf
     * legitimately depends on its own provider SDK (e.g. {@code software.amazon.awssdk},
     * {@code com.google.genai}), so only the two leaf-owned retry libraries are forbidden here --
     * never the provider SDK groupId itself.
     */
    private static final SortedMap<String, String> FORBIDDEN_DEPENDENCY_GROUP_IDS = new TreeMap<>(Map.of(
            "dev.failsafe", "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification",
            "io.github.resilience4j", "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification"));

    @Test
    void theLiveCloudLeavesHaveNoForbiddenSourceReferenceToday() {
        for (Path leaf : leafRoots()) {
            final List<String> violations = scanForForbiddenSourceReferences(javaSourcesUnder(leaf));
            Assertions.assertTrue(violations.isEmpty(),
                    "forbidden credential/retry-library source references found under " + leaf + ": " + violations);
        }
    }

    @Test
    void theLiveCloudLeavesHaveNoForbiddenDependencyToday() {
        for (Path leaf : leafRoots()) {
            final List<String> violations = scanForForbiddenDependencies(pomFilesUnder(leaf));
            Assertions.assertTrue(violations.isEmpty(),
                    "forbidden leaf-owned-retry-library Maven dependencies found under " + leaf + ": " + violations);
        }
    }

    @Test
    void theScanIsNonVacuous() {
        final List<Path> leaves = leafRoots();
        Assertions.assertEquals(3, leaves.size(),
                "expected exactly the three known N02-N04 ChatModel leaves -- update this test if a leaf was " +
                        "added, removed, or renamed");
        final List<String> knownLeafModelFiles = List.of(
                "BedrockChatModel.java", "VertexAiChatModel.java", "AzureOpenAiChatModel.java");
        for (String fileName : knownLeafModelFiles) {
            final boolean found = leaves.stream()
                    .flatMap(leaf -> javaSourcesUnder(leaf).stream())
                    .anyMatch(p -> p.getFileName().toString().equals(fileName));
            Assertions.assertTrue(found, "the leaf walk did not find known leaf source file " + fileName +
                    " -- the walk itself is broken");
        }
        final List<Path> poms = leaves.stream().flatMap(leaf -> pomFilesUnder(leaf).stream()).toList();
        Assertions.assertEquals(3, poms.size(),
                "expected exactly one pom.xml per leaf -- the pom walk itself is broken");
    }

    @Test
    void theScannerActuallyDetectsAForbiddenReferenceInAFixture() {
        final String violatingImport = "package com.example;\n\n" +
                "import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;\n\n" +
                "class Sample {}\n";
        final String violatingFullyQualifiedCallNoImport = "package com.example;\n\n" +
                "class Sample {\n" +
                "    Object retry() { return dev.failsafe.Failsafe.with(null); }\n" +
                "}\n";
        final String compliantFixture = "package com.example;\n\n" +
                "import com.viveworks.appbase.ai.cloud.AiCloudClientScope;\n" +
                "import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;\n\n" +
                "class Sample {}\n";

        Assertions.assertTrue(forbiddenReferenceIn(violatingImport).isPresent(),
                "the detector failed to flag a known forbidden credential-chain import");
        Assertions.assertTrue(forbiddenReferenceIn(violatingFullyQualifiedCallNoImport).isPresent(),
                "the detector failed to flag a fully qualified retry-library call with no import line");
        Assertions.assertTrue(forbiddenReferenceIn(compliantFixture).isEmpty(),
                "the detector flagged a compliant fixture (including a legitimate raw SDK service-client " +
                        "reference) as a false positive");
    }

    @Test
    void thePomScannerActuallyDetectsAForbiddenDependencyInAFixture() {
        final String violatingPom = "<project>" +
                "<dependencies>" +
                "<dependency><groupId>dev.failsafe</groupId>" +
                "<artifactId>failsafe</artifactId></dependency>" +
                "</dependencies>" +
                "</project>";
        final String compliantPom = "<project>" +
                "<dependencies>" +
                "<dependency><groupId>software.amazon.awssdk</groupId>" +
                "<artifactId>bedrockruntime</artifactId></dependency>" +
                "</dependencies>" +
                "</project>";

        Assertions.assertFalse(forbiddenDependenciesIn(parseXmlString(violatingPom)).isEmpty(),
                "the POM detector failed to flag a known forbidden leaf-owned retry-library dependency");
        Assertions.assertTrue(forbiddenDependenciesIn(parseXmlString(compliantPom)).isEmpty(),
                "the POM detector flagged a leaf's own legitimate provider SDK dependency as a false positive");
    }

    @Test
    void thePomScannerRejectsAPropertyIndirectedGroupIdFixture() {
        final String propertyIndirectedPom = "<project>" +
                "<dependencies>" +
                "<dependency><groupId>${retry.groupId}</groupId>" +
                "<artifactId>failsafe</artifactId></dependency>" +
                "</dependencies>" +
                "</project>";
        Assertions.assertFalse(forbiddenDependenciesIn(parseXmlString(propertyIndirectedPom)).isEmpty(),
                "the POM detector let a property-indirected groupId through unflagged -- it would be " +
                        "bypassed by exactly this coordinate even when it resolves to a forbidden one");
    }

    // --- helpers -------------------------------------------------------------------------------------

    /**
     * Locates {@code appbase-java/appbase-client/appbase-client-cloud} by walking up from the
     * working directory, then resolves each of {@link #LEAF_RELATIVE_PATHS} underneath it.
     */
    private static List<Path> leafRoots() {
        final Path here = Path.of("").toAbsolutePath();
        for (Path p = here; p != null; p = p.getParent()) {
            final Path candidate = p.resolve("appbase-java").resolve("appbase-client").resolve("appbase-client-cloud");
            if (Files.isDirectory(candidate)) {
                final List<Path> leaves = new ArrayList<>();
                for (String relative : LEAF_RELATIVE_PATHS) {
                    final Path leaf = candidate.resolve(relative);
                    if (Files.isDirectory(leaf) && Files.isRegularFile(leaf.resolve("pom.xml"))) {
                        leaves.add(leaf);
                    }
                }
                if (!leaves.isEmpty()) {
                    return leaves;
                }
            }
        }
        throw new IllegalStateException("could not locate any of the known Cloud AI leaves from " + here);
    }

    private static List<Path> javaSourcesUnder(final Path leaf) {
        try (Stream<Path> walk = Files.walk(leaf)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("failed to walk " + leaf, ex);
        }
    }

    private static List<Path> pomFilesUnder(final Path leaf) {
        try (Stream<Path> walk = Files.walk(leaf)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("pom.xml"))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("failed to walk " + leaf, ex);
        }
    }

    private static List<String> scanForForbiddenSourceReferences(final List<Path> sources) {
        final List<String> violations = new ArrayList<>();
        for (Path path : sources) {
            forbiddenReferenceIn(readFile(path)).ifPresent(hit -> violations.add(path + ": " + hit));
        }
        return violations;
    }

    private static List<String> scanForForbiddenDependencies(final List<Path> poms) {
        final List<String> violations = new ArrayList<>();
        for (Path pom : poms) {
            for (String hit : forbiddenDependenciesIn(parseXmlFile(pom))) {
                violations.add(pom + ": " + hit);
            }
        }
        return violations;
    }

    private static String readFile(final Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("failed to read " + path, ex);
        }
    }

    private static Optional<String> forbiddenReferenceIn(final String source) {
        for (Map.Entry<String, String> entry : FORBIDDEN_SOURCE_PREFIXES.entrySet()) {
            if (source.contains(entry.getKey())) {
                return Optional.of(entry.getKey() + " (" + entry.getValue() + ")");
            }
        }
        return Optional.empty();
    }

    private static List<String> forbiddenDependenciesIn(final Element project) {
        final List<String> hits = new ArrayList<>();
        final NodeList deps = project.getElementsByTagName("dependency");
        for (int i = 0; i < deps.getLength(); i++) {
            final Element dep = (Element) deps.item(i);
            final String groupId = directChildText(dep, "groupId");
            if (groupId == null) {
                continue;
            }
            if (groupId.contains("${")) {
                final String artifactId = directChildText(dep, "artifactId");
                hits.add(groupId + ":" + artifactId + " (property-indirected groupId -- this leaf requires a " +
                        "literal groupId so this scan can check it; a property reference bypasses the " +
                        "forbidden-groupId check even when it would resolve to a forbidden coordinate)");
                continue;
            }
            for (Map.Entry<String, String> forbidden : FORBIDDEN_DEPENDENCY_GROUP_IDS.entrySet()) {
                if (groupId.equals(forbidden.getKey()) || groupId.startsWith(forbidden.getKey() + ".")) {
                    final String artifactId = directChildText(dep, "artifactId");
                    hits.add(groupId + ":" + artifactId + " (" + forbidden.getValue() + ")");
                }
            }
        }
        return hits;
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

    private static Element parseXmlFile(final Path pom) {
        try {
            return hardenedDocumentBuilder().parse(pom.toFile()).getDocumentElement();
        } catch (ParserConfigurationException | SAXException | IOException ex) {
            throw new IllegalStateException("failed to parse " + pom, ex);
        }
    }

    private static Element parseXmlString(final String xml) {
        try {
            return hardenedDocumentBuilder()
                    .parse(new InputSource(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))))
                    .getDocumentElement();
        } catch (ParserConfigurationException | SAXException | IOException ex) {
            throw new IllegalStateException("failed to parse fixture XML", ex);
        }
    }

    /** Hardened against XXE (CWE-611): no DOCTYPE or external entity is ever resolved. */
    private static DocumentBuilder hardenedDocumentBuilder() throws ParserConfigurationException {
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder();
    }
}
