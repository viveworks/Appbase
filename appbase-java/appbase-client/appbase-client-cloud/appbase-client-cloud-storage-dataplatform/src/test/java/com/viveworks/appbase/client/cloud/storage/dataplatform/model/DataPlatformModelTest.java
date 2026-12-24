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
package com.viveworks.appbase.client.cloud.storage.dataplatform.model;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** AC-first canonical-value, binding, row, and token-boundary proof. */
public final class DataPlatformModelTest {
    @Test
    void test_AC3405_2_canonicalValuesRetainPrecisionZoneAndBinaryIsolation() {
        final BigDecimal decimal = new BigDecimal("1234567890.12345678901234567890");
        final OffsetDateTime timestamp = OffsetDateTime.of(2026, 12, 24, 9, 30, 0, 123, ZoneOffset.ofHours(-5));
        Assertions.assertEquals(decimal, new DataPlatformValue.DecimalValue(decimal).value());
        Assertions.assertEquals(timestamp, new DataPlatformValue.TimestampValue(timestamp).value());
        Assertions.assertEquals(LocalDate.of(2026, 12, 24),
                new DataPlatformValue.DateValue(LocalDate.of(2026, 12, 24)).value());
        Assertions.assertEquals(LocalTime.NOON, new DataPlatformValue.TimeValue(LocalTime.NOON).value());
        Assertions.assertEquals("text", new DataPlatformValue.TextValue("text").value());
        Assertions.assertTrue(new DataPlatformValue.BooleanValue(true).value());
        Assertions.assertEquals(4L, new DataPlatformValue.IntegerValue(4).value());
        Assertions.assertEquals(new DataPlatformValue.NullValue(), new DataPlatformValue.NullValue());

        final byte[] source = {1, 2};
        final DataPlatformValue.BinaryValue binary = new DataPlatformValue.BinaryValue(source);
        source[0] = 9;
        Assertions.assertArrayEquals(new byte[]{1, 2}, binary.value());
        Assertions.assertFalse(binary.toString().contains("1, 2"));
    }

    @Test
    void test_AC3405_2_bindingGrammarIsExclusiveAndStructured() {
        final QueryParameters named = QueryParameters.named(Map.of("account_id", new DataPlatformValue.IntegerValue(7)));
        final QueryParameters positional = QueryParameters.positional(List.of(new DataPlatformValue.TextValue("value")));
        Assertions.assertEquals(QueryParameters.Style.NAMED, named.getStyle());
        Assertions.assertTrue(named.getPositional().isEmpty());
        Assertions.assertEquals(QueryParameters.Style.POSITIONAL, positional.getStyle());
        Assertions.assertTrue(positional.getNamed().isEmpty());
        Assertions.assertEquals(QueryParameters.Style.NONE, QueryParameters.none().getStyle());
        Assertions.assertThrows(IllegalArgumentException.class, () -> QueryParameters.named(Map.of()));
        Assertions.assertThrows(IllegalArgumentException.class, () -> QueryParameters.positional(List.of()));
    }

    @Test
    void test_AC3405_2_rowsRequireExactSchemaWidthAndTokensAreRedacted() {
        final DataPlatformSchema schema = new DataPlatformSchema(List.of(
                new DataPlatformColumn("id", "SIGNED_INTEGER", false)));
        final DataPlatformRow row = new DataPlatformRow(schema, List.of(new DataPlatformValue.IntegerValue(1)));
        Assertions.assertEquals(1, row.values().size());
        Assertions.assertThrows(IllegalArgumentException.class, () -> new DataPlatformRow(schema, List.of()));

        final PageToken token = new PageToken("provider-secret-token", new QueryId("query"), "principal", "config");
        Assertions.assertEquals("PageToken[redacted]", token.toString());
        Assertions.assertFalse(token.toString().contains(token.getOpaqueValue()));
        Assertions.assertEquals(10, new PageRequest(10, Optional.of(token), "principal", "config").pageSize());
    }
}
