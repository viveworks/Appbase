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

package com.viveworks.appbase.client.cloud.serverless;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ServerlessFunctionConfigurationTest {

    @Test
    void builder_default_isTenSecondCloseTimeout() {
        assertEquals(Duration.ofSeconds(10), ServerlessFunctionConfiguration.builder().build().getCloseTimeout());
    }

    @Test
    void builder_customPositiveCloseTimeout_isHonored() {
        final ServerlessFunctionConfiguration configuration =
                ServerlessFunctionConfiguration.builder().closeTimeout(Duration.ofMillis(2_500)).build();
        assertEquals(Duration.ofMillis(2_500), configuration.getCloseTimeout());
    }

    @Test
    void builder_zeroCloseTimeout_failsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ServerlessFunctionConfiguration.builder().closeTimeout(Duration.ZERO).build());
    }

    @Test
    void builder_negativeCloseTimeout_failsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ServerlessFunctionConfiguration.builder().closeTimeout(Duration.ofSeconds(-1)).build());
    }

    @Test
    void builder_nullCloseTimeout_failsClosed() {
        assertThrows(NullPointerException.class,
                () -> ServerlessFunctionConfiguration.builder().closeTimeout(null).build());
    }
}
