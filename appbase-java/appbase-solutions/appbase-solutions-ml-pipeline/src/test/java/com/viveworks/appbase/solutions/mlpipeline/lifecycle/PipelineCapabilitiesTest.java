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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

class PipelineCapabilitiesTest {
    @Test
    void test_AC3816_10_empty_capability_requirement_is_satisfied() {
        var supported = new PipelineCapabilities(EnumSet.noneOf(PipelineCapability.class));

        supported.requireAll(Collections.emptySet());
    }

    @Test
    void test_AC3816_11_unsupported_override_capability_fails_closed() {
        var supported = new PipelineCapabilities(EnumSet.complementOf(EnumSet.of(PipelineCapability.SERVING)));
        assertThrows(IllegalStateException.class,
                () -> supported.requireAll(EnumSet.allOf(PipelineCapability.class)));
    }
}
