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

class IdentityValidationExceptionTest {

    @Test
    void exposesOnlyTheStableReason() {
        final String plantedBearer = "planted-bearer-that-must-never-escape";
        final IdentityValidationException failure = IdentityValidationException.forReason(
                IdentityValidationFailureReason.INVALID_SIGNATURE);

        Assertions.assertEquals(IdentityValidationFailureReason.INVALID_SIGNATURE, failure.getReason());
        Assertions.assertFalse(failure.getMessage().contains(plantedBearer));
        Assertions.assertNull(failure.getCause());
    }

    @Test
    void rejectsANullReason() {
        Assertions.assertThrows(NullPointerException.class,
                () -> IdentityValidationException.forReason(null));
    }
}
