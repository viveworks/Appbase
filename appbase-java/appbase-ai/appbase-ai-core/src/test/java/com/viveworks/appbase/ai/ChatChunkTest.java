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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
class ChatChunkTest {

    private static final Usage ZERO_USAGE = new Usage(0, 0, 0, BigDecimal.ZERO);

    @Test
    void aNonTerminalChunkHasNeitherFinishReasonNorUsage() {
        final ChatChunk chunk = new ChatChunk("partial", null, null);
        assertFalse(chunk.isTerminal());
    }

    @Test
    void aTerminalChunkHasBothFinishReasonAndUsage() {
        final ChatChunk chunk = new ChatChunk("", FinishReason.STOP, ZERO_USAGE);
        assertTrue(chunk.isTerminal());
    }

    @Test
    void finishReasonWithoutUsageIsRejected() {
        assertThrows(ChatValidationException.class, () -> new ChatChunk("", FinishReason.STOP, null));
    }

    @Test
    void usageWithoutFinishReasonIsRejected() {
        assertThrows(ChatValidationException.class, () -> new ChatChunk("", null, ZERO_USAGE));
    }
}
