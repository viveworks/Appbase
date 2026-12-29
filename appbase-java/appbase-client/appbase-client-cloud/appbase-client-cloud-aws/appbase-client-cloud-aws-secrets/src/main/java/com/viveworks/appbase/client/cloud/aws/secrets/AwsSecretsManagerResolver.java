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

package com.viveworks.appbase.client.cloud.aws.secrets;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.secrets.SecretAccessException;
import com.viveworks.appbase.client.cloud.secrets.SecretFailureReason;
import com.viveworks.appbase.client.cloud.secrets.SecretLocator;
import com.viveworks.appbase.client.cloud.secrets.SecretPolicy;
import com.viveworks.appbase.client.cloud.secrets.SecretReference;
import com.viveworks.appbase.client.cloud.secrets.SecretResolver;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerAsyncClient;
import software.amazon.awssdk.services.secretsmanager.model.ListSecretVersionIdsRequest;
import software.amazon.awssdk.services.secretsmanager.model.SecretVersionsListEntry;

import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * AWS Secrets Manager metadata adapter. It never requests or exposes secret values.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AwsSecretsManagerResolver implements SecretResolver {

    private static final String CURRENT_STAGE = "AWSCURRENT";

    private final Map<SecretLocator, String> bindings;
    private final Function<String, Flux<SecretVersionsListEntry>> versions;
    private final Clock clock;
    private final ConcurrentMap<SecretLocator, Cached> currentCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<SecretLocator, AtomicLong> generations = new ConcurrentHashMap<>();

    /**
     * Creates a reference-only resolver with exact, trusted tenant/connection bindings.
     * The injected client owns its credentials, transport, and lifecycle.
     *
     * @param client asynchronous SDK client
     * @param bindings exact neutral locator to provider secret ID mapping
     * @param clock cache clock
     */
    public AwsSecretsManagerResolver(final SecretsManagerAsyncClient client,
            final Map<SecretLocator, String> bindings, final Clock clock) {
        this(bindings, clock, sdkVersions(Objects.requireNonNull(client, "client")));
    }

    AwsSecretsManagerResolver(final Map<SecretLocator, String> bindings, final Clock clock,
            final Function<String, Flux<SecretVersionsListEntry>> versions) {
        Objects.requireNonNull(bindings, "bindings");
        final Map<SecretLocator, String> copy = new HashMap<>();
        bindings.forEach((locator, providerId) -> {
            if (locator == null || providerId == null || providerId.isEmpty()) {
                throw new IllegalArgumentException("invalid secret binding");
            }
            copy.put(locator, providerId);
        });
        this.bindings = Collections.unmodifiableMap(copy);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.versions = Objects.requireNonNull(versions, "versions");
    }

    @Override
    public Mono<SecretReference> resolve(final SecretLocator locator, final SecretPolicy policy) {
        return Mono.defer(() -> {
            final String providerId = requireBinding(locator, policy);
            final long generation = generation(locator);
            final Cached cached = currentCache.get(locator);
            if (cached != null && cached.generation == generation && !policy.getMaxCacheAge().isZero()
                    && clock.instant().isBefore(cached.fetchedAt.plus(policy.getMaxCacheAge()))) {
                return Mono.just(cached.reference);
            }
            return fetch(providerId, locator, entry -> entry.versionStages().contains(CURRENT_STAGE),
                    SecretFailureReason.NOT_FOUND)
                    .doOnNext(reference -> {
                        if (!policy.getMaxCacheAge().isZero() && generation(locator) == generation) {
                            currentCache.put(locator, new Cached(reference, clock.instant(), generation));
                        }
                    });
        });
    }

    @Override
    public Mono<SecretReference> resolveVersion(final SecretLocator locator, final String versionId,
            final SecretPolicy policy) {
        return Mono.defer(() -> {
            final String providerId = requireBinding(locator, policy);
            final String exactVersion = requireVersion(versionId);
            return fetch(providerId, locator, entry -> exactVersion.equals(entry.versionId()),
                    SecretFailureReason.VERSION_NOT_FOUND);
        });
    }

    @Override
    public Mono<Void> invalidate(final SecretLocator locator, final SecretPolicy policy) {
        return Mono.fromRunnable(() -> {
            requireBinding(locator, policy);
            generations.computeIfAbsent(locator, ignored -> new AtomicLong()).incrementAndGet();
            currentCache.remove(locator);
        });
    }

    private Mono<SecretReference> fetch(final String providerId, final SecretLocator locator,
            final java.util.function.Predicate<SecretVersionsListEntry> selector,
            final SecretFailureReason missing) {
        // FluxSink.onRequest waits for downstream demand; MonoSink invokes it on subscription.
        return Flux.<SecretReference>create(sink -> {
            final AtomicBoolean started = new AtomicBoolean();
            sink.onRequest(ignored -> {
                if (started.compareAndSet(false, true)) {
                    try {
                        final Disposable subscription = Flux.defer(() -> versions.apply(providerId))
                                .filter(selector)
                                .map(entry -> new SecretReference(locator, entry.versionId()))
                                .next()
                                .subscribe(reference -> {
                                    sink.next(reference);
                                    sink.complete();
                                }, sink::error, sink::complete);
                        sink.onCancel(subscription);
                    } catch (RuntimeException error) {
                        sink.error(error);
                    }
                }
            });
        }).next().switchIfEmpty(Mono.error(SecretAccessException.forReason(missing)))
                .onErrorMap(error -> !(error instanceof SecretAccessException),
                        error -> SecretAccessException.forReason(SecretFailureReason.PROVIDER_UNAVAILABLE));
    }

    private String requireBinding(final SecretLocator locator, final SecretPolicy policy) {
        if (locator == null || policy == null
                || !locator.getTenantId().equals(policy.getTenantId())
                || !locator.getConnectionId().equals(policy.getConnectionId())) {
            throw SecretAccessException.forReason(SecretFailureReason.POLICY_MISMATCH);
        }
        final String providerId = bindings.get(locator);
        if (providerId == null) {
            throw SecretAccessException.forReason(SecretFailureReason.NOT_FOUND);
        }
        return providerId;
    }

    private static String requireVersion(final String versionId) {
        try {
            return SafeIdentifiers.require(versionId, "versionId");
        } catch (RuntimeException error) {
            throw SecretAccessException.forReason(SecretFailureReason.VERSION_NOT_FOUND);
        }
    }

    private long generation(final SecretLocator locator) {
        return generations.computeIfAbsent(locator, ignored -> new AtomicLong()).get();
    }

    private static Function<String, Flux<SecretVersionsListEntry>> sdkVersions(
            final SecretsManagerAsyncClient client) {
        return providerId -> Flux.from(client.listSecretVersionIdsPaginator(
                ListSecretVersionIdsRequest.builder().secretId(providerId).includeDeprecated(true).build()))
                .concatMapIterable(response -> response.versions());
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
