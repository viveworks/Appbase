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

package com.viveworks.appbase.client.cloud.core;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class SafeIdentifiersTest {

    @Test
    void acceptsARealisticShortLiteral() {
        Assertions.assertEquals("putObject", SafeIdentifiers.require("putObject", "op"));
    }

    @Test
    void acceptsExactlyTheLengthBound() {
        final String atBound = "a" + "b".repeat(127);
        Assertions.assertEquals(atBound, SafeIdentifiers.require(atBound, "op"));
    }

    @Test
    void rejectsNull() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require(null, "op"));
    }

    @Test
    void rejectsBlank() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require("", "op"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require(" ", "op"));
    }

    @Test
    void rejectsOverTheLengthBound() {
        final String overBound = "a" + "b".repeat(128);
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require(overBound, "op"));
    }

    @Test
    void rejectsReservedDelimitersAndSecretShapedCharacters() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require("a:b", "op"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require("a|b", "op"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> SafeIdentifiers.require("a+b/c=", "op"));
    }

    @Test
    void rejectionMessageNeverEchoesTheRejectedValue() {
        final String sentinelSecret = "super-secret-token-value-should-never-appear-in-a-message";

        final IllegalArgumentException thrown = Assertions.assertThrows(IllegalArgumentException.class,
                () -> SafeIdentifiers.require(sentinelSecret + ":with-colon", "op"));

        Assertions.assertFalse(thrown.getMessage().contains(sentinelSecret));
    }

    @Test
    void rejectsAPlantedUnboundedArgumentNameRatherThanLettingItReachTheMessageUnvalidated() {
        final String plantedUnboundedArgumentName = "a".repeat(500);

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> SafeIdentifiers.require("putObject", plantedUnboundedArgumentName));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> SafeIdentifiers.require("putObject", null));
    }
}
