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

package com.viveworks.appbase.client.cloud.secrets;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Deterministic reference-only fake for the shared contract suite. Publication and outage
 * controls are fixture methods; no secret material is accepted, stored, or returned.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class InMemorySecretResolver implements SecretResolver {

    private final Clock clock;
    private final ConcurrentMap<SecretLocator, Versions> versions = new ConcurrentHashMap<>();
    private final ConcurrentMap<SecretLocator, Cached> currentCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<SecretLocator, AtomicLong> generations = new ConcurrentHashMap<>();
    private final Set<SecretLocator> unavailable = ConcurrentHashMap.newKeySet();
    private final AtomicLong workCount = new AtomicLong();

    public InMemorySecretResolver() {
        this(Clock.systemUTC());
    }

    public InMemorySecretResolver(final Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock must not be null");
        }
        this.clock = clock;
    }

    /**
     * Publishes a version as current without accepting its value. Cache is unchanged until expiry
     * or invalidation.
     *
     * @param locator exact fixture scope
     * @param versionId version identifier, never a secret value
     * @return this fake
     */
    public InMemorySecretResolver publishVersion(final SecretLocator locator, final String versionId) {
        requireLocator(locator);
        final String version = SafeIdentifiers.require(versionId, "versionId");
        versions.compute(locator, (ignored, prior) -> {
            final Set<String> available = new LinkedHashSet<>(
                    prior == null ? Collections.emptySet() : prior.available);
            available.add(version);
            return new Versions(version, Collections.unmodifiableSet(available));
        });
        return this;
    }

    /**
     * Revokes an exact version; a cached current reference is cleared by {@link #invalidate}.
     *
     * @param locator exact fixture scope
     * @param versionId version identifier
     * @return this fake
     */
    public InMemorySecretResolver revokeVersion(final SecretLocator locator, final String versionId) {
        requireLocator(locator);
        final String version = SafeIdentifiers.require(versionId, "versionId");
        versions.computeIfPresent(locator, (ignored, prior) -> {
            final Set<String> available = new LinkedHashSet<>(prior.available);
            available.remove(version);
            final String current = version.equals(prior.current) ? null : prior.current;
            return new Versions(current, Collections.unmodifiableSet(available));
        });
        return this;
    }

    /**
     * Simulates a provider outage for one exact locator. A still-fresh reference cache may be used.
     *
     * @param locator exact fixture scope
     * @param value whether the provider is unavailable
     * @return this fake
     */
    public InMemorySecretResolver setUnavailable(final SecretLocator locator, final boolean value) {
        requireLocator(locator);
        if (value) {
            unavailable.add(locator);
        } else {
            unavailable.remove(locator);
        }
        return this;
    }

    public long getWorkCount() {
        return workCount.get();
    }

    @Override
    public Mono<SecretReference> resolve(final SecretLocator locator, final SecretPolicy policy) {
        return Mono.defer(() -> Mono.fromSupplier(() -> resolveNow(locator, policy)));
    }

    @Override
    public Mono<SecretReference> resolveVersion(
            final SecretLocator locator, final String versionId, final SecretPolicy policy)
    {
        return Mono.defer(() -> Mono.fromSupplier(() -> resolveVersionNow(locator, versionId, policy)));
    }

    @Override
    public Mono<Void> invalidate(final SecretLocator locator, final SecretPolicy policy) {
        return Mono.defer(() -> Mono.fromRunnable(() -> {
            requireScope(locator, policy);
            workCount.incrementAndGet();
            generations.computeIfAbsent(locator, ignored -> new AtomicLong()).incrementAndGet();
            currentCache.remove(locator);
        }));
    }

    private SecretReference resolveNow(final SecretLocator locator, final SecretPolicy policy) {
        requireScope(locator, policy);
        workCount.incrementAndGet();
        final Instant now = clock.instant();
        final long generation = generations.computeIfAbsent(locator, ignored -> new AtomicLong()).get();
        final Cached cached = currentCache.get(locator);
        if (cached != null && cached.generation == generation && !policy.getMaxCacheAge().isZero() &&
                now.isBefore(cached.fetchedAt.plus(policy.getMaxCacheAge())))
        {
            return cached.reference;
        }
        if (unavailable.contains(locator)) {
            throw failure(SecretFailureReason.PROVIDER_UNAVAILABLE);
        }
        final Versions available = versions.get(locator);
        if (available == null || available.current == null) {
            throw failure(SecretFailureReason.NOT_FOUND);
        }
        final SecretReference reference = new SecretReference(locator, available.current);
        if (!policy.getMaxCacheAge().isZero()) {
            currentCache.put(locator, new Cached(reference, now, generation));
        }
        return reference;
    }

    private SecretReference resolveVersionNow(
            final SecretLocator locator, final String versionId, final SecretPolicy policy)
    {
        requireScope(locator, policy);
        workCount.incrementAndGet();
        final String version = SafeIdentifiers.require(versionId, "versionId");
        if (unavailable.contains(locator)) {
            throw failure(SecretFailureReason.PROVIDER_UNAVAILABLE);
        }
        final Versions available = versions.get(locator);
        if (available == null || !available.available.contains(version)) {
            throw failure(SecretFailureReason.VERSION_NOT_FOUND);
        }
        return new SecretReference(locator, version);
    }

    private static void requireScope(final SecretLocator locator, final SecretPolicy policy) {
        if (locator == null || policy == null ||
                !locator.getTenantId().equals(policy.getTenantId()) ||
                !locator.getConnectionId().equals(policy.getConnectionId()))
        {
            throw failure(SecretFailureReason.POLICY_MISMATCH);
        }
    }

    private static void requireLocator(final SecretLocator locator) {
        if (locator == null) {
            throw new IllegalArgumentException("locator must not be null");
        }
    }

    private static SecretAccessException failure(final SecretFailureReason reason) {
        return SecretAccessException.forReason(reason);
    }

    private static final class Versions {

        private final String current;
        private final Set<String> available;

        private Versions(final String current, final Set<String> available) {
            this.current = current;
            this.available = available;
        }
    }

    private static final class Cached {

        private final SecretReference reference;
        private final Instant fetchedAt;
        private final long generation;

        private Cached(final SecretReference reference, final Instant fetchedAt, final long generation) {
            this.reference = reference;
            this.fetchedAt = fetchedAt;
            this.generation = generation;
        }
    }
}
