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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class UsageTest {

    @Test
    void aWellFormedUsageConstructsSuccessfully() {
        final Usage usage = new Usage(10, 20, 30, new BigDecimal("0.05"));
        assertEquals(30, usage.totalTokens());
    }

    @Test
    void negativePromptTokensAreRejected() {
        assertThrows(ChatValidationException.class, () -> new Usage(-1, 0, 0, BigDecimal.ZERO));
    }

    @Test
    void negativeCompletionTokensAreRejected() {
        assertThrows(ChatValidationException.class, () -> new Usage(0, -1, 0, BigDecimal.ZERO));
    }

    @Test
    void totalTokensLessThanTheSumOfPromptAndCompletionIsRejected() {
        assertThrows(ChatValidationException.class, () -> new Usage(10, 10, 15, BigDecimal.ZERO));
    }

    @Test
    void totalTokensEqualToTheSumIsAccepted() {
        final Usage usage = new Usage(10, 10, 20, BigDecimal.ZERO);
        assertEquals(20, usage.totalTokens());
    }

    @Test
    void totalTokensGreaterThanTheSumIsAccepted() {
        final Usage usage = new Usage(10, 10, 25, BigDecimal.ZERO);
        assertEquals(25, usage.totalTokens());
    }

    @Test
    void negativeCostIsRejected() {
        assertThrows(ChatValidationException.class, () -> new Usage(0, 0, 0, new BigDecimal("-0.01")));
    }
}
