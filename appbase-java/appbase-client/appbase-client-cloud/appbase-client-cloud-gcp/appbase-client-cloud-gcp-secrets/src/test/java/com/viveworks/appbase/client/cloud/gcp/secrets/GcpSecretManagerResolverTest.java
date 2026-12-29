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

import com.google.api.core.SettableApiFuture;
import com.google.api.gax.rpc.UnaryCallable;
import com.google.cloud.secretmanager.v1.GetSecretVersionRequest;
import com.google.cloud.secretmanager.v1.SecretManagerServiceClient;
import com.google.cloud.secretmanager.v1.SecretVersion;
import com.viveworks.appbase.client.cloud.secrets.SecretAccessException;
import com.viveworks.appbase.client.cloud.secrets.SecretFailureReason;
import com.viveworks.appbase.client.cloud.secrets.SecretLocator;
import com.viveworks.appbase.client.cloud.secrets.SecretPolicy;
import com.viveworks.appbase.client.cloud.secrets.SecretReference;
import com.viveworks.appbase.client.cloud.secrets.SecretResolver;
import com.viveworks.appbase.client.cloud.secrets.testkit.SecretResolverContractTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runs the shared neutral suite against a controlled Google Secret Manager metadata transport.
 *
 * @author Navaneeth Mysore G
 */
public final class GcpSecretManagerResolverTest extends SecretResolverContractTest {

    private static final String RESOURCE = "projects/project-1/secrets/internal-secret";
    private static final String FIRST_VERSION = "1";
    private static final String SECOND_VERSION = "2";

    private final MutableClock clock = new MutableClock();
    private final SecretLocator locator = new SecretLocator("tenant", "connection", "secret");
    private final SecretPolicy policy = new SecretPolicy("tenant", "connection", Duration.ofMinutes(5));
    private final Set<String> available = new LinkedHashSet<>();
    private final AtomicLong work = new AtomicLong();
    private String current;
    private boolean unavailable;
    private final SecretResolver resolver = new GcpSecretManagerResolver(
            Collections.singletonMap(locator, RESOURCE), clock, name -> Mono.defer(() -> {
                work.incrementAndGet();
                if (unavailable) {
                    return Mono.error(new IllegalStateException("provider resource must be redacted"));
                }
                final String requested = name.substring((RESOURCE + "/versions/").length());
                final String version = "latest".equals(requested) ? current : requested;
                if (!available.contains(version)) {
                    return Mono.empty();
                }
                return Mono.just(metadata(RESOURCE, version, SecretVersion.State.ENABLED));
            }));

    @Test
    void sdkBoundaryUsesOnlyVersionMetadata() {
        final SecretManagerServiceClient client = Mockito.mock(SecretManagerServiceClient.class);
        @SuppressWarnings("unchecked")
        final UnaryCallable<GetSecretVersionRequest, SecretVersion> callable = Mockito.mock(UnaryCallable.class);
        final SettableApiFuture<SecretVersion> future = SettableApiFuture.create();
        Mockito.when(client.getSecretVersionCallable()).thenReturn(callable);
        Mockito.when(callable.futureCall(Mockito.any(GetSecretVersionRequest.class))).thenReturn(future);
        final SecretResolver sdkResolver = new GcpSecretManagerResolver(client,
                Collections.singletonMap(locator, RESOURCE), clock);
        future.set(metadata(RESOURCE, FIRST_VERSION, SecretVersion.State.ENABLED));

        StepVerifier.create(sdkResolver.resolveVersion(locator, FIRST_VERSION, policy))
                .expectNext(new SecretReference(locator, FIRST_VERSION))
                .verifyComplete();

        final ArgumentCaptor<GetSecretVersionRequest> request =
                ArgumentCaptor.forClass(GetSecretVersionRequest.class);
        Mockito.verify(callable).futureCall(request.capture());
        Assertions.assertEquals(RESOURCE + "/versions/" + FIRST_VERSION, request.getValue().getName());
        Mockito.verify(client).getSecretVersionCallable();
        Mockito.verifyNoMoreInteractions(client);
    }

    @Test
    void disabledVersionAndForeignMetadataFailClosed() {
        final SecretResolver disabled = new GcpSecretManagerResolver(
                Collections.singletonMap(locator, RESOURCE), clock,
                name -> Mono.just(metadata(RESOURCE, FIRST_VERSION, SecretVersion.State.DISABLED)));
        StepVerifier.create(disabled.resolveVersion(locator, FIRST_VERSION, policy))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.VERSION_NOT_FOUND))
                .verify();

        final SecretResolver foreign = new GcpSecretManagerResolver(
                Collections.singletonMap(locator, RESOURCE), clock,
                name -> Mono.just(metadata("projects/other-project/secrets/secret", FIRST_VERSION,
                        SecretVersion.State.ENABLED)));
        StepVerifier.create(foreign.resolve(locator, policy))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.PROVIDER_UNAVAILABLE))
                .verify();

        final SecretResolver wrongVersion = new GcpSecretManagerResolver(
                Collections.singletonMap(locator, RESOURCE), clock,
                name -> Mono.just(metadata(RESOURCE, SECOND_VERSION, SecretVersion.State.ENABLED)));
        StepVerifier.create(wrongVersion.resolveVersion(locator, FIRST_VERSION, policy))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.PROVIDER_UNAVAILABLE))
                .verify();
    }

    @Test
    void nonnumericVersionIsRejectedWithoutProviderWork() {
        final long before = work.get();
        StepVerifier.create(resolver.resolveVersion(locator, "latest", policy))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.VERSION_NOT_FOUND))
                .verify();
        Assertions.assertEquals(before, work.get());
    }

    @Override
    protected SecretResolver resolver() {
        return resolver;
    }

    @Override
    protected SecretLocator locator() {
        return locator;
    }

    @Override
    protected SecretPolicy policy() {
        return policy;
    }

    @Override
    protected String firstVersion() {
        return FIRST_VERSION;
    }

    @Override
    protected String secondVersion() {
        return SECOND_VERSION;
    }

    @Override
    protected void publish(final String versionId) {
        available.add(versionId);
        current = versionId;
    }

    @Override
    protected void setUnavailable(final boolean value) {
        unavailable = value;
    }

    @Override
    protected void advance(final Duration duration) {
        clock.advance(duration);
    }

    @Override
    protected long workCount() {
        return work.get();
    }

    private static SecretVersion metadata(final String resource, final String version,
            final SecretVersion.State state)
    {
        return SecretVersion.newBuilder().setName(resource + "/versions/" + version).setState(state).build();
    }

    private static boolean hasReason(final Throwable error, final SecretFailureReason reason) {
        return error instanceof SecretAccessException &&
                ((SecretAccessException) error).getReason() == reason;
    }

    private static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        private void advance(final Duration duration) {
            now = now.plus(duration);
        }
    }
}
