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

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class MaterializationLeaseManagerTest {

    @Test
    void ac3076_4SuccessFailureDeadlineAndCancellationAllReleaseTheLease() {
        assertCleanup(Mono.just("ok"), MaterializationCleanup.SUCCEEDED, false);
        assertCleanup(Mono.error(new IllegalStateException("provider failed")), MaterializationCleanup.FAILED, false);
        assertCleanup(Mono.error(new TimeoutException("deadline")), MaterializationCleanup.DEADLINE_EXCEEDED, false);
        assertCleanup(Mono.never(), MaterializationCleanup.CANCELLED, true);
    }

    private static void assertCleanup(
            final Mono<String> operation,
            final MaterializationCleanup expected,
            final boolean cancel)
    {
        final AtomicReference<MaterializationCleanup> observed = new AtomicReference<>();
        final MaterializationLeaseManager manager = manager(observed);
        if (cancel) {
            StepVerifier.create(manager.withLease(request(), ignored -> operation))
                    .thenCancel()
                    .verify();
        } else if (expected == MaterializationCleanup.SUCCEEDED) {
            StepVerifier.create(manager.withLease(request(), ignored -> operation))
                    .expectNext("ok")
                    .verifyComplete();
        } else {
            StepVerifier.create(manager.withLease(request(), ignored -> operation))
                    .expectError()
                    .verify();
        }
        Assertions.assertEquals(expected, observed.get());
    }

    private static MaterializationLeaseManager manager(
            final AtomicReference<MaterializationCleanup> observed)
    {
        return new MaterializationLeaseManager() {
            @Override
            public Mono<MaterializationLease> acquire(final MaterializationRequest request) {
                return Mono.just(new MaterializationLease(
                        "lease-42", CloudProvider.AWS, "ca-central-1", Instant.now().plusSeconds(60)));
            }

            @Override
            public Mono<Void> release(
                    final MaterializationLease lease,
                    final MaterializationCleanup cleanup)
            {
                return Mono.fromRunnable(() -> observed.set(cleanup));
            }
        };
    }

    private static MaterializationRequest request() {
        return new MaterializationRequest(
                "tenant-42",
                "private/object.png",
                CloudProvider.AWS,
                "ca-central-1",
                "ca-central-1",
                "vision-moderation",
                "consent-42",
                Duration.ofMinutes(5),
                false);
    }
}
