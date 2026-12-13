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

package com.viveworks.appbase.dataeng.subjectregistry;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PublicApiBaselineTest {
    private static final String PACKAGE_NAME = "com.viveworks.appbase.dataeng.subjectregistry";
    private static final String PACKAGE_PATH = "com/viveworks/appbase/dataeng/subjectregistry";

    @Test
    void builtPublicTypesMatchCommittedBaseline() throws Exception {
        final Set<String> expected;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getClass().getResourceAsStream("/api-baseline.txt"), StandardCharsets.UTF_8)))
        {
            expected = reader.lines().filter(line -> !line.isBlank())
                    .collect(Collectors.toCollection(TreeSet::new));
        }
        final Path classesRoot = Path.of(CanonicalSubjectRef.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        final Set<String> actual;
        try (var files = Files.list(classesRoot.resolve(PACKAGE_PATH))) {
            actual = files.map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".class") && !name.contains("$"))
                    .map(name -> PACKAGE_NAME + "." + name.substring(0, name.length() - 6))
                    .filter(PublicApiBaselineTest::isPublic)
                    .collect(Collectors.toCollection(TreeSet::new));
        }
        assertEquals(expected, actual);
    }

    private static boolean isPublic(final String className) {
        try {
            return Modifier.isPublic(Class.forName(className).getModifiers());
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
