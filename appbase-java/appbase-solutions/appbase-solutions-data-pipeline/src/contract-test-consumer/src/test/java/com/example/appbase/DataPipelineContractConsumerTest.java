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
package com.example.appbase;

import static org.junit.jupiter.api.Assertions.assertSame;

import com.viveworks.appbase.solutions.datapipeline.DataPipelineTransform;
import com.viveworks.appbase.solutions.datapipeline.PipelineRow;
import com.viveworks.appbase.solutions.datapipeline.PipelineStage;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DataPipelineContractConsumerTest {
    @Test
    void publicSpiIsUsableWithoutInternalPackages() {
        final Instant now = Instant.parse("2026-12-07T00:00:00Z");
        final PipelineRow row = new PipelineRow("event-1", "partition-0", "offset-1",
                now, now, now, 1, Map.of("source", "consumer"), "digest", Map.of());
        assertSame(row, DataPipelineTransform.passThrough().transform(
                PipelineStage.RAW, PipelineStage.BRONZE, row));
    }
}
