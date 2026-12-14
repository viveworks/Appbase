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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * P01-E03 N01 (Appbase Multi-cloud AI Model Serving, Spec AC3): "no AI leaf reimplements
 * credential discovery ... or SDK client construction." A Bedrock/Vertex AI/Azure OpenAI leaf
 * must obtain its provider SDK client only through the injected
 * {@link com.viveworks.appbase.ai.cloud.AiCloudClientScope} -- never by importing a provider
 * SDK's own credential-provider chain or a raw HTTP-client builder directly.
 *
 * <p>This test walks every {@code .java} source file under the live {@code appbase-ai} reactor
 * from disk (it parses no bytecode and runs no build) for a forbidden import, exactly the same
 * house style as {@code appbase-core}'s {@code FailsafeIntegrationTestWiringConventionTest}. No
 * N02-N04 leaf exists yet, so today's real scan is honestly expected to find zero matches --
 * {@link #theLiveAppbaseAiReactorHasNoForbiddenImportToday()} proves that directly, so a future
 * leaf's forbidden import fails THIS test the moment it lands, not after. Separately,
 * {@link #theScannerActuallyDetectsAForbiddenImportInAFixture()} proves the detector itself is
 * not vacuous, using embedded fixture text (never compiled as real Java) rather than a real leaf
 * that does not exist yet.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudBoundaryDependencyConventionTest {

    /**
     * Forbidden import prefixes: provider SDK credential-provider chains and raw HTTP-client
     * builders a leaf must never construct directly (it must go through
     * {@code appbase-client-cloud-core}'s {@code CloudClientFactory} instead), plus the two
     * retry libraries this codebase has never used (the shared mechanism is
     * {@code CloudRetrySpecs}). Keyed by prefix, valued by a short human reason for the "why"
     * (used only in failure messages).
     */
    private static final SortedMap<String, String> FORBIDDEN_IMPORT_PREFIXES = new TreeMap<>(Map.of(
            "software.amazon.awssdk.auth.credentials.",
            "AWS credential-provider chain -- use the injected CloudClientFactory",
            "software.amazon.awssdk.http.",
            "raw AWS SDK HTTP client construction -- use appbase-client-cloud-aws-httpclient",
            "com.google.auth.", "GCP credential chain -- use the injected CloudClientFactory",
            "com.google.api.client.http.", "raw GCP HTTP client construction -- use the injected CloudClientFactory",
            "com.azure.identity.", "Azure credential chain -- use the injected CloudClientFactory",
            "com.azure.core.http.", "raw Azure HTTP pipeline/client construction -- use the injected CloudClientFactory",
            "dev.failsafe.", "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification",
            "io.github.resilience4j.", "leaf-owned retry library -- use CloudRetrySpecs.backoffWithClassification"));

    private static final Pattern IMPORT_LINE = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+)");

    @Test
    void theLiveAppbaseAiReactorHasNoForbiddenImportToday() {
        final Path reactor = aiReactorRoot();
        final List<String> violations = scanForForbiddenImports(javaSourcesUnder(reactor));
        Assertions.assertTrue(violations.isEmpty(),
                "forbidden Cloud-boundary-bypassing imports found under appbase-ai: " + violations);
    }

    @Test
    void theScanIsNonVacuous() {
        final Path reactor = aiReactorRoot();
        final List<Path> sources = javaSourcesUnder(reactor);
        Assertions.assertFalse(sources.isEmpty(), "the appbase-ai source walk found nothing -- the walk itself is broken");
        Assertions.assertTrue(sources.stream().anyMatch(p -> p.getFileName().toString().equals("AiCloudClientScope.java")),
                "the walk did not find this module's own known source file -- the walk itself is broken");
    }

    @Test
    void theScannerActuallyDetectsAForbiddenImportInAFixture() {
        final String violatingFixture = "package com.example;\n\n" +
                "import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;\n\n" +
                "class Sample {}\n";
        final String compliantFixture = "package com.example;\n\n" +
                "import com.viveworks.appbase.ai.cloud.AiCloudClientScope;\n\n" +
                "class Sample {}\n";

        Assertions.assertTrue(forbiddenImportIn(violatingFixture).isPresent(),
                "the detector failed to flag a known forbidden import -- it would be vacuously green " +
                        "against a real leaf too");
        Assertions.assertTrue(forbiddenImportIn(compliantFixture).isEmpty(),
                "the detector flagged a compliant fixture as a false positive");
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

    private static List<String> scanForForbiddenImports(final List<Path> sources) {
        return sources.stream()
                .map(path -> {
                    try {
                        return Map.entry(path, Files.readString(path, StandardCharsets.UTF_8));
                    } catch (IOException ex) {
                        throw new UncheckedIOException("failed to read " + path, ex);
                    }
                })
                .flatMap(entry -> forbiddenImportIn(entry.getValue())
                        .stream()
                        .map(hit -> entry.getKey() + ": " + hit))
                .toList();
    }

    /** Returns the matched forbidden import (plus its reason) if {@code source} carries one. */
    private static java.util.Optional<String> forbiddenImportIn(final String source) {
        return source.lines()
                .map(IMPORT_LINE::matcher)
                .filter(Matcher::find)
                .map(matcher -> matcher.group(1))
                .flatMap(imported -> FORBIDDEN_IMPORT_PREFIXES.entrySet().stream()
                        .filter(prefix -> imported.startsWith(prefix.getKey()))
                        .map(prefix -> imported + " (" + prefix.getValue() + ")"))
                .findFirst();
    }
}
