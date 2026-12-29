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

import com.viveworks.appbase.client.cloud.secrets.testkit.SecretResolverContractTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Deterministic reference-only fake binding for the shared suite.
 *
 * @author Navaneeth Mysore G
 */
public final class InMemorySecretResolverTest extends SecretResolverContractTest {

    private final MutableClock clock = new MutableClock();
    private final InMemorySecretResolver fake = new InMemorySecretResolver(clock);
    private final SecretLocator locator = new SecretLocator("tenant-one", "connection-one", "database-password");
    private final SecretPolicy policy = new SecretPolicy("tenant-one", "connection-one", Duration.ofMinutes(5));

    @Override
    protected SecretResolver resolver() {
        return fake;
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
        return "version-one";
    }

    @Override
    protected String secondVersion() {
        return "version-two";
    }

    @Override
    protected void publish(final String versionId) {
        fake.publishVersion(locator, versionId);
    }

    @Override
    protected void setUnavailable(final boolean value) {
        fake.setUnavailable(locator, value);
    }

    @Override
    protected void advance(final Duration duration) {
        clock.advance(duration);
    }

    @Override
    protected long workCount() {
        return fake.getWorkCount();
    }

    @Test
    void revokedVersionIsUnavailableAfterInvalidation() {
        fake.publishVersion(locator, firstVersion());
        StepVerifier.create(fake.resolve(locator, policy)).expectNextCount(1).verifyComplete();
        fake.revokeVersion(locator, firstVersion());
        StepVerifier.create(fake.invalidate(locator, policy)).verifyComplete();
        StepVerifier.create(fake.resolve(locator, policy))
                .expectErrorMatches(error -> error instanceof SecretAccessException &&
                        ((SecretAccessException) error).getReason() == SecretFailureReason.NOT_FOUND)
                .verify();
        StepVerifier.create(fake.resolveVersion(locator, firstVersion(), policy))
                .expectErrorMatches(error -> error instanceof SecretAccessException &&
                        ((SecretAccessException) error).getReason() == SecretFailureReason.VERSION_NOT_FOUND)
                .verify();
    }

    @Test
    void modelsRejectProviderUrisAndNeverPrintCoordinates() {
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new SecretLocator("tenant-one", "connection-one", "https://vault/secret"));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new SecretReference(locator, "provider/secret/version"));
        Assertions.assertFalse(locator.toString().contains("database-password"));
        Assertions.assertFalse(policy.toString().contains("tenant-one"));
        Assertions.assertFalse(new SecretReference(locator, firstVersion()).toString().contains(firstVersion()));
        Assertions.assertThrows(IllegalArgumentException.class,
                () -> new SecretPolicy("tenant-one", "connection-one", Duration.ofHours(2)));
    }

    private static final class MutableClock extends Clock {

        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) {
                throw new IllegalArgumentException("test clock is UTC only");
            }
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        private void advance(final Duration duration) {
            now.updateAndGet(current -> current.plus(duration));
        }
    }
}
