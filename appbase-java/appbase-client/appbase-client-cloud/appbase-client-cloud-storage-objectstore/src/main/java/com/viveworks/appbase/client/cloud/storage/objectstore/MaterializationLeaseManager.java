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

import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * Acquires and releases object-store-owned staging leases. Implementations must authorize the
 * tenant, enforce placement policy, encrypt and audit materialization, schedule TTL deletion,
 * make {@link #release} idempotent, and keep cleanup running when a caller cancels locally.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface MaterializationLeaseManager {

    /**
     * Authorizes and stages one object.
     *
     * @param request policy and source coordinates
     * @return an opaque provider-leaf lease
     */
    Mono<MaterializationLease> acquire(MaterializationRequest request);

    /**
     * Conditionally renews the current generation, rotating its bearer capability. Implementations
     * must reject a stale generation and must never extend the absolute lease term beyond 24 hours
     * from the original acquisition.
     *
     * @param current current lease generation
     * @param extension positive requested extension
     * @return a replacement lease with a rotated capability and higher generation
     */
    Mono<MaterializationLease> renew(MaterializationLease current, Duration extension);

    /**
     * Idempotently invalidates the reference and deletes staged content.
     *
     * @param lease lease to release
     * @param cleanup local terminal reason
     * @return completes once reference and staged content are absent
     */
    Mono<Void> release(MaterializationLease lease, MaterializationCleanup cleanup);

    /**
     * Runs one provider operation under a lease and binds every terminal path to cleanup.
     *
     * @param request policy and source coordinates
     * @param operation provider operation receiving only the opaque lease
     * @param <T> operation result type
     * @return operation result after success/error cleanup; cancellation starts independent cleanup
     */
    default <T> Mono<T> withLease(
            final MaterializationRequest request,
            final Function<MaterializationLease, ? extends Publisher<T>> operation)
    {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(operation, "operation must not be null");
        return Mono.usingWhen(
                acquire(request),
                lease -> Mono.from(Objects.requireNonNull(
                        operation.apply(lease), "operation publisher must not be null")),
                lease -> release(lease, MaterializationCleanup.SUCCEEDED),
                (lease, failure) -> release(lease, cleanupFor(failure))
                        .onErrorResume(cleanupFailure -> Mono.empty()),
                lease -> release(lease, MaterializationCleanup.CANCELLED));
    }

    private static MaterializationCleanup cleanupFor(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof TimeoutException) {
                return MaterializationCleanup.DEADLINE_EXCEEDED;
            }
            current = current.getCause();
        }
        return MaterializationCleanup.FAILED;
    }
}
