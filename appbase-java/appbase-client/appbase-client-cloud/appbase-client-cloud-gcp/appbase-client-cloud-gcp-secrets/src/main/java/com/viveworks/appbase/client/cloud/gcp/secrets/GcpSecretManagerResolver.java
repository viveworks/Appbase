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

package com.viveworks.appbase.client.cloud.gcp.secrets;

import com.google.api.core.ApiFuture;
import com.google.api.core.ApiFutureCallback;
import com.google.api.core.ApiFutures;
import com.google.api.gax.rpc.NotFoundException;
import com.google.cloud.secretmanager.v1.GetSecretVersionRequest;
import com.google.cloud.secretmanager.v1.SecretManagerServiceClient;
import com.google.cloud.secretmanager.v1.SecretVersion;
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
import java.util.regex.Pattern;

/**
 * Google Secret Manager metadata adapter. It never requests or exposes secret values.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class GcpSecretManagerResolver implements SecretResolver {

    private static final Pattern SECRET_RESOURCE = Pattern.compile(
            "^projects/[A-Za-z0-9][A-Za-z0-9._-]{0,127}" +
                    "(?:/locations/[A-Za-z0-9][A-Za-z0-9._-]{0,127})?" +
                    "/secrets/[A-Za-z0-9][A-Za-z0-9_-]{0,127}$");
    private static final Pattern VERSION_NUMBER = Pattern.compile("^[1-9][0-9]*$");
    private static final String LATEST = "latest";

    private final Map<SecretLocator, String> bindings;
    private final Function<String, Mono<SecretVersion>> metadata;
    private final Clock clock;
    private final ConcurrentMap<SecretLocator, Cached> currentCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<SecretLocator, AtomicLong> generations = new ConcurrentHashMap<>();

    /**
     * Creates a reference-only resolver with exact, trusted tenant/connection bindings.
     * The injected client owns its credentials, transport, and lifecycle.
     *
     * @param client Google Secret Manager client
     * @param bindings exact neutral locator to GCP secret resource name mapping
     * @param clock cache clock
     */
    public GcpSecretManagerResolver(final SecretManagerServiceClient client,
            final Map<SecretLocator, String> bindings, final Clock clock)
    {
        this(bindings, clock, sdkMetadata(Objects.requireNonNull(client, "client")));
    }

    GcpSecretManagerResolver(final Map<SecretLocator, String> bindings, final Clock clock,
            final Function<String, Mono<SecretVersion>> metadata)
    {
        Objects.requireNonNull(bindings, "bindings");
        final Map<SecretLocator, String> copy = new HashMap<>();
        bindings.forEach((locator, resource) -> {
            if (locator == null || resource == null || !SECRET_RESOURCE.matcher(resource).matches()) {
                throw new IllegalArgumentException("invalid secret binding");
            }
            copy.put(locator, resource);
        });
        this.bindings = Collections.unmodifiableMap(copy);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.metadata = Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public Mono<SecretReference> resolve(final SecretLocator locator, final SecretPolicy policy) {
        return Mono.defer(() -> {
            final String resource = requireBinding(locator, policy);
            final long generation = generation(locator);
            final Cached cached = currentCache.get(locator);
            if (cached != null && cached.generation == generation && !policy.getMaxCacheAge().isZero() &&
                    clock.instant().isBefore(cached.fetchedAt.plus(policy.getMaxCacheAge())))
            {
                return Mono.just(cached.reference);
            }
            return fetch(resource, locator, LATEST, SecretFailureReason.NOT_FOUND)
                    .doOnNext(reference -> {
                        if (!policy.getMaxCacheAge().isZero() && generation(locator) == generation) {
                            currentCache.put(locator, new Cached(reference, clock.instant(), generation));
                        }
                    });
        });
    }

    @Override
    public Mono<SecretReference> resolveVersion(final SecretLocator locator, final String versionId,
            final SecretPolicy policy)
    {
        return Mono.defer(() -> {
            final String resource = requireBinding(locator, policy);
            return fetch(resource, locator, requireVersion(versionId), SecretFailureReason.VERSION_NOT_FOUND);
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

    private Mono<SecretReference> fetch(final String resource, final SecretLocator locator,
            final String requestedVersion, final SecretFailureReason missing)
    {
        final String requestName = resource + "/versions/" + requestedVersion;
        // FluxSink.onRequest waits for downstream demand; MonoSink invokes it on subscription.
        return Flux.<SecretReference>create(sink -> {
            final AtomicBoolean started = new AtomicBoolean();
            sink.onRequest(ignored -> {
                if (started.compareAndSet(false, true)) {
                    final Disposable subscription = Mono.defer(() -> metadata.apply(requestName))
                            .flatMap(version -> reference(resource, locator, requestedVersion, version))
                            .subscribe(reference -> {
                                sink.next(reference);
                                sink.complete();
                            }, sink::error, sink::complete);
                    sink.onCancel(subscription);
                }
            });
        }).next().switchIfEmpty(Mono.error(SecretAccessException.forReason(missing)))
                .onErrorMap(error -> !(error instanceof SecretAccessException),
                        error -> SecretAccessException.forReason(error instanceof NotFoundException ?
                                missing : SecretFailureReason.PROVIDER_UNAVAILABLE));
    }

    private static Mono<SecretReference> reference(final String resource, final SecretLocator locator,
            final String requestedVersion, final SecretVersion version)
    {
        final String prefix = resource + "/versions/";
        if (version == null || !version.getName().startsWith(prefix)) {
            return Mono.error(SecretAccessException.forReason(SecretFailureReason.PROVIDER_UNAVAILABLE));
        }
        final String actualVersion = version.getName().substring(prefix.length());
        if (!VERSION_NUMBER.matcher(actualVersion).matches() ||
                (!LATEST.equals(requestedVersion) && !requestedVersion.equals(actualVersion)))
            return Mono.error(SecretAccessException.forReason(SecretFailureReason.PROVIDER_UNAVAILABLE));
        }
        if (version.getState() != SecretVersion.State.ENABLED) {
            return Mono.empty();
        }
        return Mono.just(new SecretReference(locator, actualVersion));
    }

    private String requireBinding(final SecretLocator locator, final SecretPolicy policy) {
        if (locator == null || policy == null ||
                !locator.getTenantId().equals(policy.getTenantId()) ||
                !locator.getConnectionId().equals(policy.getConnectionId()))
        {
            throw SecretAccessException.forReason(SecretFailureReason.POLICY_MISMATCH);
        }
        final String resource = bindings.get(locator);
        if (resource == null) {
            throw SecretAccessException.forReason(SecretFailureReason.NOT_FOUND);
        }
        return resource;
    }

    private static String requireVersion(final String versionId) {
        try {
            final String safe = SafeIdentifiers.require(versionId, "versionId");
            if (!VERSION_NUMBER.matcher(safe).matches()) {
                throw new IllegalArgumentException("invalid version ID");
            }
            return safe;
        } catch (IllegalArgumentException error) {
            throw SecretAccessException.forReason(SecretFailureReason.VERSION_NOT_FOUND);
        }
    }

    private long generation(final SecretLocator locator) {
        return generations.computeIfAbsent(locator, ignored -> new AtomicLong()).get();
    }

    private static Function<String, Mono<SecretVersion>> sdkMetadata(final SecretManagerServiceClient client) {
        return name -> Mono.create(sink -> {
            final GetSecretVersionRequest request = GetSecretVersionRequest.newBuilder().setName(name).build();
            final ApiFuture<SecretVersion> future = client.getSecretVersionCallable().futureCall(request);
            ApiFutures.addCallback(future, new ApiFutureCallback<SecretVersion>() {
                @Override
                public void onSuccess(final SecretVersion version) {
                    sink.success(version);
                }

                @Override
                public void onFailure(final Throwable error) {
                    sink.error(error);
                }
            }, Runnable::run);
            sink.onCancel(() -> future.cancel(true));
        });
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
