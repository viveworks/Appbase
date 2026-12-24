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
package com.viveworks.appbase.client.cloud.storage.dataplatform;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/** Public boundary proof: read-only operations and provider-neutral signatures only. */
public final class DataPlatformApiBoundaryTest {
    @Test
    void test_AC3405_1_publicClientHasOnlyFourReadOnlyOperations() {
        final Set<String> names = Arrays.stream(DataPlatformClient.class.getDeclaredMethods())
                .map(Method::getName)
                .collect(Collectors.toSet());
        Assertions.assertEquals(Set.of("submit", "rows", "status", "cancel"), names);
        Arrays.stream(DataPlatformClient.class.getDeclaredMethods())
                .flatMap(method -> Arrays.stream(method.getParameterTypes()))
                .map(Class::getName)
                .forEach(name -> Assertions.assertFalse(name.contains("snowflake") || name.contains("databricks") ||
                        name.startsWith("java.sql") || name.startsWith("io.r2dbc")));
    }
}
