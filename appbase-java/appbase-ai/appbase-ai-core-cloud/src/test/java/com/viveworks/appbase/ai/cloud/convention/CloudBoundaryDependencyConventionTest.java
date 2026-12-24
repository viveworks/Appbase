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

package com.viveworks.appbase.ai.cloud.convention;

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
 * P01-E03 N01 (Appbase Multi-cloud AI Model Serving, Spec AC3): "no AI leaf reimplements
 * credential discovery ... or SDK client construction." A Bedrock/Vertex AI/Azure OpenAI leaf
 * must obtain its provider SDK client only through the injected
 * {@link com.viveworks.appbase.ai.cloud.AiCloudClientScope} -- never by importing a provider
 * SDK's own credential-provider chain, a raw HTTP-client builder, a service-client builder, or a
 * fully-qualified reference to any of those that omits the import; never by adding a provider
 * SDK or leaf-owned retry library as a Maven dependency either.
 *
 * <p>This test walks every {@code .java} and {@code pom.xml} file under the live
 * {@code appbase-ai} reactor from disk (it parses no bytecode and runs no build) for a forbidden
 * source reference or dependency coordinate, the same house style as {@code appbase-core}'s
 * {@code FailsafeIntegrationTestWiringConventionTest}. The source scan is a whole-file
 * occurrence check, not an import-line-only check, specifically because a leaf can bypass an
 * import-line scan with a fully qualified call (round-1 review finding H3) -- the convention
 * test's own file is excluded from that scan since it legitimately documents the forbidden
 * prefixes as literal strings (verified not to be the only thing excluded:
 * {@link #onlyThisDetectorFileIsExcludedFromTheLiveScanNotTheWholePackage()}).
 *
 * <p>No N02-N04 leaf exists yet, so today's real scan is honestly expected to find zero matches
 * -- {@link #theLiveAppbaseAiReactorHasNoForbiddenSourceReferenceToday()} and
 * {@link #theLiveAppbaseAiReactorHasNoForbiddenDependencyToday()} prove that directly, so a
 * future leaf's forbidden reference or dependency fails THIS test the moment it lands, not
 * after. Separately, {@link #theScannerActuallyDetectsAForbiddenReferenceInAFixture()} and
 * {@link #thePomScannerActuallyDetectsAForbiddenDependencyInAFixture()} prove the detectors
 * themselves are not vacuous, using embedded fixture text (never compiled/parsed as a real
 * module) rather than a real leaf that does not exist yet.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudBoundaryDependencyConventionTest {

    /**
     * Forbidden source-reference prefixes: provider SDK credential-provider chains, raw
     * HTTP-client builders, and raw service-client namespaces a leaf must never construct or
     * reference directly (it must go through {@code appbase-client-cloud-core}'s
     * {@code CloudClientFactory} instead), plus the two retry libraries this codebase has never
     * used (the shared mechanism is {@code CloudRetrySpecs}). Keyed by prefix, valued by a short
     * human reason for the "why" (used only in failure messages). Matched anywhere in a file's
     * text, not just on an import line -- a fully qualified reference carries the same prefix
     * even with no import statement at all.
     */
    private static final SortedMap<String, String> FORBIDDEN_SOURCE_PREFIXES = new TreeMap<>(Map.ofEntries(
            Map.entry("software.amazon.awssdk.auth.credentials.",
                    "AWS credential-provider chain -- use the injected CloudClientFactory"),
            Map.entry("software.amazon.awssdk.http.",
                    "raw AWS SDK HTTP client construction -- use appbase-client-cloud-aws-httpclient"),
            Map.entry("software.amazon.awssdk.services.",
                    "raw AWS service-client construction (e.g. BedrockRuntimeClient) -- " +
                            "use the injected CloudClientFactory"),
            Map.entry("com.google.auth.",
                    "GCP credential chain -- use the injected CloudClientFactory"),
            Map.entry("com.google.api.client.http.",
                    "raw GCP HTTP client construction -- use the injected CloudClientFactory"),
            Map.entry("com.google.cloud.",
                    "raw GCP service-client construction (e.g. Vertex AI clients) -- use the injected CloudClientFactory"),
            Map.entry("com.google.genai.",
                    "raw GCP Vertex AI/Gemini service-client construction (com.google.cloud:google-cloud-vertexai's " +
                            "generative-AI module was deprecated 2025-06-24, shut down 2026-06-24; " +
                            "com.google.genai:google-genai is its current replacement) -- " +
                            "use the injected CloudClientFactory"),
            Map.entry("com.azure.identity.",
                    "Azure credential chain -- use the injected CloudClientFactory"),
            Map.entry("com.azure.core.http.",
                    "raw Azure HTTP pipeline/client construction -- use the injected CloudClientFactory"),
            Map.entry("com.azure.ai.",
                    "raw Azure AI/OpenAI service-client construction -- use the injected CloudClientFactory"),
            Map.entry("com.openai.",
                    "raw Azure OpenAI service-client construction (com.azure:azure-ai-openai \"won't receive " +
                            "updates in its current form\" per its own README, and com.azure:azure-ai-inference " +
                            "was retired 2026-08-26; com.openai:openai-java is Microsoft's current guidance " +
                            "for Java callers, including against Azure OpenAI's v1-compatible endpoint) -- " +
                            "use the injected CloudClientFactory"),
            Map.entry("dev.failsafe.",
                    "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification"),
            Map.entry("io.github.resilience4j.",
                    "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification")));

    /**
     * Forbidden Maven dependency {@code groupId} prefixes for anything under the
     * {@code appbase-ai} reactor's own POMs -- a leaf adding one of these as a declared
     * dependency can bypass a pure source-text scan entirely (round-1 review finding H3) even
     * before writing a single forbidden import or call. {@code appbase-client-cloud-aws} and
     * siblings legitimately depend on these groupIds one layer down in the Cloud layer; this
     * check is scoped to {@code appbase-ai} specifically, which must never depend on them
     * directly.
     */
    private static final SortedMap<String, String> FORBIDDEN_DEPENDENCY_GROUP_IDS = new TreeMap<>(Map.of(
            "software.amazon.awssdk",
            "raw AWS SDK dependency -- use the injected CloudClientFactory (appbase-client-cloud-core)",
            "com.google.auth", "raw GCP credential dependency -- use the injected CloudClientFactory",
            "com.google.cloud", "raw GCP service-client dependency -- use the injected CloudClientFactory",
            "com.google.genai", "raw GCP Vertex AI/Gemini service-client dependency -- use the injected CloudClientFactory",
            "com.azure", "raw Azure SDK dependency -- use the injected CloudClientFactory",
            "com.openai", "raw Azure OpenAI service-client dependency -- use the injected CloudClientFactory",
            "dev.failsafe", "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification",
            "io.github.resilience4j", "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification"));

    @Test
    void theLiveAppbaseAiReactorHasNoForbiddenSourceReferenceToday() {
        final Path reactor = aiReactorRoot();
        final List<String> violations = scanForForbiddenSourceReferences(javaSourcesUnder(reactor));
        Assertions.assertTrue(violations.isEmpty(),
                "forbidden Cloud-boundary-bypassing source references found under appbase-ai: " + violations);
    }

    @Test
    void theLiveAppbaseAiReactorHasNoForbiddenDependencyToday() {
        final Path reactor = aiReactorRoot();
        final List<String> violations = scanForForbiddenDependencies(pomFilesUnder(reactor));
        Assertions.assertTrue(violations.isEmpty(),
                "forbidden Cloud-boundary-bypassing Maven dependencies found under appbase-ai: " + violations);
    }

    @Test
    void theScanIsNonVacuous() {
        final Path reactor = aiReactorRoot();
        final List<Path> sources = javaSourcesUnder(reactor);
        Assertions.assertFalse(sources.isEmpty(), "the appbase-ai source walk found nothing -- the walk itself is broken");
        Assertions.assertTrue(sources.stream().anyMatch(p -> p.getFileName().toString().equals("AiCloudClientScope.java")),
                "the walk did not find this module's own known source file -- the walk itself is broken");
        final List<Path> poms = pomFilesUnder(reactor);
        Assertions.assertFalse(poms.isEmpty(), "the appbase-ai pom walk found nothing -- the walk itself is broken");
    }

    /**
     * The only reason the live source scan can find zero matches today while this very file
     * legitimately contains every forbidden prefix as documentation text is the explicit,
     * single-file exclusion in {@link #scanForForbiddenSourceReferences}. Proves that exclusion
     * is exactly this one file, not the whole {@code convention} package (round-2 review finding
     * H2: a package-wide exclusion would silently pass a real forbidden reference planted in any
     * sibling file of this package), by scanning this file's own real on-disk content directly
     * and by checking a hypothetical sibling file's path is not excluded.
     */
    @Test
    void onlyThisDetectorFileIsExcludedFromTheLiveScanNotTheWholePackage() {
        final Path conventionPackage = aiReactorRoot()
                .resolve("appbase-ai-core-cloud/src/test/java/com/viveworks/appbase/ai/cloud/convention");
        final Path thisFile =
                conventionPackage.resolve(CloudBoundaryDependencyConventionTest.class.getSimpleName() + ".java");
        Assertions.assertTrue(Files.isRegularFile(thisFile), "could not locate this test's own source file at " + thisFile);
        final String ownSource = readFile(thisFile);
        Assertions.assertTrue(forbiddenReferenceIn(ownSource).isPresent(),
                "this file no longer carries any forbidden prefix as documentation text -- " +
                        "the self-exclusion this test exists to prove is now untestable, update the fixture");
        Assertions.assertTrue(isExcludedFromLiveScan(thisFile),
                "this file is not excluded from the live scan despite legitimately documenting forbidden prefixes");
        final Path hypotheticalSiblingFile = conventionPackage.resolve("SomeOtherConventionFixture.java");
        Assertions.assertFalse(isExcludedFromLiveScan(hypotheticalSiblingFile),
                "a sibling file in this same package is excluded from the live scan too -- " +
                        "the exclusion is package-wide, not scoped to this one detector file");
    }

    @Test
    void theScannerActuallyDetectsAForbiddenReferenceInAFixture() {
        final String violatingImport = "package com.example;\n\n" +
                "import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;\n\n" +
                "class Sample {}\n";
        final String violatingFullyQualifiedCallNoImport = "package com.example;\n\n" +
                "class Sample {\n" +
                "    Object client() { return software.amazon.awssdk.services.bedrockruntime" +
                ".BedrockRuntimeAsyncClient.builder(); }\n" +
                "}\n";
        final String compliantFixture = "package com.example;\n\n" +
                "import com.viveworks.appbase.ai.cloud.AiCloudClientScope;\n\n" +
                "class Sample {}\n";

        Assertions.assertTrue(forbiddenReferenceIn(violatingImport).isPresent(),
                "the detector failed to flag a known forbidden import -- it would be vacuously green " +
                        "against a real leaf too");
        Assertions.assertTrue(forbiddenReferenceIn(violatingFullyQualifiedCallNoImport).isPresent(),
                "the detector failed to flag a fully qualified call with no import line -- " +
                        "exactly the bypass an import-line-only scan misses");
        Assertions.assertTrue(forbiddenReferenceIn(compliantFixture).isEmpty(),
                "the detector flagged a compliant fixture as a false positive");
    }

    @Test
    void thePomScannerActuallyDetectsAForbiddenDependencyInAFixture() {
        final String violatingPom = "<project>" +
                "<dependencies>" +
                "<dependency><groupId>software.amazon.awssdk</groupId>" +
                "<artifactId>bedrockruntime</artifactId></dependency>" +
                "</dependencies>" +
                "</project>";
        final String compliantPom = "<project>" +
                "<dependencies>" +
                "<dependency><groupId>com.viveworks.appbase</groupId>" +
                "<artifactId>appbase-client-cloud-core</artifactId></dependency>" +
                "</dependencies>" +
                "</project>";

        Assertions.assertFalse(forbiddenDependenciesIn(parseXmlString(violatingPom)).isEmpty(),
                "the POM detector failed to flag a known forbidden dependency -- it would be vacuously " +
                        "green against a real leaf's POM too");
        Assertions.assertTrue(forbiddenDependenciesIn(parseXmlString(compliantPom)).isEmpty(),
                "the POM detector flagged a compliant dependency as a false positive");
    }

    /**
     * Round-2 review finding H2: a property-indirected {@code groupId} element, with a value
     * such as {@code ${aws.sdk.groupId}}, does not textually equal or start with any entry in
     * {@link #FORBIDDEN_DEPENDENCY_GROUP_IDS}, so the plain equality/prefix check used to flag
     * it unconditionally, regardless of what the property would resolve to.
     */
    @Test
    void thePomScannerRejectsAPropertyIndirectedGroupIdFixture() {
        final String propertyIndirectedPom = "<project>" +
                "<dependencies>" +
                "<dependency><groupId>${aws.sdk.groupId}</groupId>" +
                "<artifactId>bedrockruntime</artifactId></dependency>" +
                "</dependencies>" +
                "</project>";
        Assertions.assertFalse(forbiddenDependenciesIn(parseXmlString(propertyIndirectedPom)).isEmpty(),
                "the POM detector let a property-indirected groupId through unflagged -- it would " +
                        "be bypassed by exactly this coordinate even when it resolves to a forbidden one");
    }

    // --- helpers -------------------------------------------------------------------------------------

    /** Locates {@code appbase-java/appbase-ai} by walking up from the working directory. */
    private static Path aiReactorRoot() {
        final Path here = Path.of("").toAbsolutePath();
        for (Path p = here; p != null; p = p.getParent()) {
            final Path candidate = p.resolve("appbase-java").resolve("appbase-ai");
            if (Files.isDirectory(candidate) && Files.isRegularFile(candidate.resolve("pom.xml"))) {
                return candidate;
            }
        }
        throw new IllegalStateException("could not locate the appbase-java/appbase-ai reactor from " + here);
    }

    private static List<Path> javaSourcesUnder(final Path reactor) {
        try (Stream<Path> walk = Files.walk(reactor)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("failed to walk " + reactor, ex);
        }
    }

    private static List<Path> pomFilesUnder(final Path reactor) {
        try (Stream<Path> walk = Files.walk(reactor)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("pom.xml"))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("failed to walk " + reactor, ex);
        }
    }

    /**
     * Excludes exactly this detector's own source file from the live scan: it legitimately
     * documents every forbidden prefix as literal text (in this class's own Javadoc and the
     * {@code FORBIDDEN_*} maps), which would otherwise self-flag the moment the scan stopped
     * being import-line-restricted. Scoped to this one file, not the whole {@code convention}
     * package (round-2 review finding H2: the earlier, package-wide exclusion would silently
     * pass a real forbidden reference planted in any sibling file of this package, such as a
     * future convention test fixture).
     */
    private static boolean isExcludedFromLiveScan(final Path path) {
        return path.getFileName().toString().equals(CloudBoundaryDependencyConventionTest.class.getSimpleName() + ".java");
    }

    private static List<String> scanForForbiddenSourceReferences(final List<Path> sources) {
        final List<String> violations = new ArrayList<>();
        for (Path path : sources) {
            if (isExcludedFromLiveScan(path)) {
                continue;
            }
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

    /**
     * Returns the matched forbidden prefix (plus its reason) if {@code source} carries one
     * anywhere -- an import line, a fully qualified call with no import, or any other textual
     * occurrence. Deliberately not restricted to import lines (round-1 review finding H3: an
     * import-line-only scan is bypassed by a fully qualified call).
     */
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
                hits.add(groupId + ":" + artifactId + " (property-indirected groupId -- this " +
                        "reactor requires a literal groupId so this scan can check it; a " +
                        "property reference bypasses the forbidden-groupId check even when it " +
                        "would resolve to a forbidden coordinate, round-2 review finding H2)");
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
