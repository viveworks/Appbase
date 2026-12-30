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

package com.viveworks.appbase.client.cloud.aws.lambda;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LambdaQualifierTest {

    @Test
    void version_holdsItsOwnKindAndValue() {
        final LambdaQualifier qualifier = LambdaQualifier.version("3");
        assertEquals(LambdaQualifier.Kind.VERSION, qualifier.getKind());
        assertEquals("3", qualifier.getValue());
    }

    @Test
    void alias_holdsItsOwnKindAndValue() {
        final LambdaQualifier qualifier = LambdaQualifier.alias("PROD");
        assertEquals(LambdaQualifier.Kind.ALIAS, qualifier.getKind());
        assertEquals("PROD", qualifier.getValue());
    }

    @Test
    void alias_acceptsAwsAliasCharactersIncludingLeadingUnderscore() {
        assertEquals("_PROD-2", LambdaQualifier.alias("_PROD-2").getValue());
    }

    @Test
    void version_rejectsAliasNamesAndAwsLatestToken() {
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.version("PROD"));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.version("v3"));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.version("$LATEST"));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.version("3-4"));
    }

    @Test
    void alias_rejectsNumericVersionsAndNonAwsAliasCharacters() {
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.alias("3"));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.alias("003"));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.alias("PROD.v2"));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.alias(""));
    }

    @Test
    void bothKinds_rejectValuesLongerThanTheInvokeQualifierLimit() {
        final String overlong = "1".repeat(129);
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.version(overlong));
        assertThrows(IllegalArgumentException.class, () -> LambdaQualifier.alias("A" + overlong));
    }
}
