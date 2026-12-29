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

import com.viveworks.appbase.client.cloud.secrets.SecretAccessException;
import com.viveworks.appbase.client.cloud.secrets.SecretFailureReason;
import com.viveworks.appbase.client.cloud.secrets.SecretLocator;
import com.viveworks.appbase.client.cloud.secrets.SecretPolicy;
import com.viveworks.appbase.client.cloud.secrets.SecretResolver;
import com.viveworks.appbase.client.cloud.secrets.testkit.SecretResolverContractTest;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerAsyncClient;
import software.amazon.awssdk.services.secretsmanager.model.ListSecretVersionIdsRequest;
import software.amazon.awssdk.services.secretsmanager.model.SecretVersionsListEntry;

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
 * Runs the shared neutral suite against a controlled AWS metadata transport.
 *
 * @author Navaneeth Mysore G
 */
public final class AwsSecretsManagerResolverTest extends SecretResolverContractTest {

    private static final String PROVIDER_ID = "internal-provider-id";
    private static final String FIRST_VERSION = "version-one";
    private static final String SECOND_VERSION = "version-two";

    private final MutableClock clock = new MutableClock();
    private final SecretLocator locator = new SecretLocator("tenant", "connection", "secret");
    private final SecretPolicy policy = new SecretPolicy("tenant", "connection", Duration.ofMinutes(5));
    private final Set<String> available = new LinkedHashSet<>();
    private final AtomicLong work = new AtomicLong();
    private String current;
    private boolean unavailable;
    private final SecretResolver resolver = new AwsSecretsManagerResolver(
            Collections.singletonMap(locator, PROVIDER_ID), clock, providerId -> Flux.defer(() -> {
                if (unavailable) {
                    return Flux.error(new IllegalStateException("provider details must be removed"));
                }
                return Flux.fromIterable(available).map(version -> SecretVersionsListEntry.builder()
                        .versionId(version)
                        .versionStages(version.equals(current) ?
                                Collections.singletonList("AWSCURRENT") : Collections.emptyList())
                        .build()).doOnRequest(ignored -> work.incrementAndGet());
            }));

    @Test
    void sdkBoundaryUsesOnlyVersionMetadata() {
        final SecretsManagerAsyncClient client = Mockito.mock(SecretsManagerAsyncClient.class);
        final SecretResolver sdkResolver = new AwsSecretsManagerResolver(client,
                Collections.singletonMap(locator, PROVIDER_ID), clock);
        StepVerifier.create(sdkResolver.resolveVersion(locator, FIRST_VERSION, policy))
                .expectErrorMatches(error -> error instanceof SecretAccessException &&
                        ((SecretAccessException) error).getReason() ==
                                SecretFailureReason.PROVIDER_UNAVAILABLE &&
                        !error.getMessage().contains(PROVIDER_ID))
                .verify();
        Mockito.verify(client).listSecretVersionIdsPaginator(
                Mockito.any(ListSecretVersionIdsRequest.class));
        Mockito.verifyNoMoreInteractions(client);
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
