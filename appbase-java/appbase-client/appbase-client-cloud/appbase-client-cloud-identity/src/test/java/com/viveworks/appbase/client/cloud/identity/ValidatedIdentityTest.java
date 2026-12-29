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

package com.viveworks.appbase.client.cloud.identity;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

class ValidatedIdentityTest {

    @Test
    void retainsOnlyAnImmutableNormalizedProjection() {
        final Map<String, String> claims = new LinkedHashMap<>();
        claims.put("role", "reader");
        final ValidatedIdentity identity = new ValidatedIdentity("subject-1", claims);

        claims.put("role", "writer");

        Assertions.assertEquals(Map.of("role", "reader"), identity.getClaims());
        Assertions.assertThrows(UnsupportedOperationException.class,
                () -> identity.getClaims().put("scope", "admin"));
        Assertions.assertFalse(identity.toString().contains("subject-1"));
        Assertions.assertFalse(identity.toString().contains("reader"));
    }

    @Test
    void rejectsUnsafeClaimShapes() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIdentity("subject", Map.of("bad claim", "value")));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new ValidatedIdentity("subject", Map.of("role", "bad\nvalue")));
    }
}
