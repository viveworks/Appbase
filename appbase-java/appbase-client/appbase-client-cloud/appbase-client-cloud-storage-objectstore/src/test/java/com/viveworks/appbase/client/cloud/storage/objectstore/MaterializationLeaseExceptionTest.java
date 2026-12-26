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

package com.viveworks.appbase.client.cloud.storage.objectstore;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MaterializationLeaseExceptionTest {

    @Test
    void factoriesExposeStableKindsWithoutSensitiveCoordinates() {
        final String sensitive = "tenant-42/private/object.png/consent-42/lease-secret";
        final IllegalStateException cause = new IllegalStateException(sensitive);
        final List<MaterializationLeaseException> failures = Arrays.asList(
                MaterializationLeaseException.conflict(),
                MaterializationLeaseException.unauthorized(),
                MaterializationLeaseException.expiredOrStale(),
                MaterializationLeaseException.cleanupPending(cause),
                MaterializationLeaseException.outcomeUnknown(cause));

        Assertions.assertEquals(MaterializationLeaseException.Kind.CONFLICT, failures.get(0).getKind());
        Assertions.assertEquals(MaterializationLeaseException.Kind.UNAUTHORIZED, failures.get(1).getKind());
        Assertions.assertEquals(
                MaterializationLeaseException.Kind.EXPIRED_OR_STALE, failures.get(2).getKind());
        Assertions.assertEquals(
                MaterializationLeaseException.Kind.CLEANUP_PENDING, failures.get(3).getKind());
        Assertions.assertEquals(
                MaterializationLeaseException.Kind.OUTCOME_UNKNOWN, failures.get(4).getKind());
        failures.forEach(failure -> Assertions.assertFalse(failure.getMessage().contains(sensitive)));
    }
}
