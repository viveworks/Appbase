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

/**
 * Provider-reported token usage without pricing assumptions.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param inputTokens consumed input tokens
 * @param outputTokens produced output tokens
 * @since 2.0.0
 */
public record TokenUsage(long inputTokens, long outputTokens) {

    /** Validates non-negative counters and rejects an unrepresentable total. */
    public TokenUsage {
        if (inputTokens < 0 || outputTokens < 0) {
            throw new ChatValidationException("token usage must not be negative");
        }
        try {
            Math.addExact(inputTokens, outputTokens);
        } catch (ArithmeticException exception) {
            throw new ChatValidationException("total token usage overflowed");
        }
    }

    /**
     * Returns the total while rejecting an overflowing provider report.
     *
     * @return input plus output tokens
     */
    public long totalTokens() {
        return inputTokens + outputTokens;
    }
}
