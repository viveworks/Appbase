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

package com.viveworks.appbase.client.cloud.secrets.testkit;

import com.viveworks.appbase.client.cloud.secrets.SecretAccessException;
import com.viveworks.appbase.client.cloud.secrets.SecretFailureReason;
import com.viveworks.appbase.client.cloud.secrets.SecretLocator;
import com.viveworks.appbase.client.cloud.secrets.SecretPolicy;
import com.viveworks.appbase.client.cloud.secrets.SecretReference;
import com.viveworks.appbase.client.cloud.secrets.SecretResolver;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Duration;

/**
 * Shared behavioral suite for neutral and provider secret-reference resolvers. Fixture hooks
 * publish only version identifiers; implementations must not pass raw secret material through
 * this contract.
 *
 * @author Navaneeth Mysore G
 */
public abstract class SecretResolverContractTest {

    protected abstract SecretResolver resolver();

    protected abstract SecretLocator locator();

    protected abstract SecretPolicy policy();

    protected abstract String firstVersion();

    protected abstract String secondVersion();

    protected abstract void publish(String versionId);

    protected abstract void setUnavailable(boolean value);

    protected abstract void advance(Duration duration);

    protected abstract long workCount();

    @Test
    protected void resolvesOnlyVersionedReferences() {
        publish(firstVersion());
        final SecretReference expected = new SecretReference(locator(), firstVersion());
        StepVerifier.create(resolver().resolve(locator(), policy()))
                .expectNext(expected)
                .verifyComplete();
        StepVerifier.create(resolver().resolveVersion(locator(), firstVersion(), policy()))
                .expectNext(expected)
                .verifyComplete();
        Assertions.assertFalse(expected.toString().contains(firstVersion()));
    }

    @Test
    protected void rotationIsVisibleAfterExactCacheInvalidation() {
        publish(firstVersion());
        StepVerifier.create(resolver().resolve(locator(), policy()))
                .expectNext(new SecretReference(locator(), firstVersion()))
                .verifyComplete();
        publish(secondVersion());
        StepVerifier.create(resolver().resolve(locator(), policy()))
                .expectNext(new SecretReference(locator(), firstVersion()))
                .verifyComplete();
        StepVerifier.create(resolver().invalidate(locator(), policy())).verifyComplete();
        StepVerifier.create(resolver().resolve(locator(), policy()))
                .expectNext(new SecretReference(locator(), secondVersion()))
                .verifyComplete();
        StepVerifier.create(resolver().resolveVersion(locator(), firstVersion(), policy()))
                .expectNext(new SecretReference(locator(), firstVersion()))
                .verifyComplete();
    }

    @Test
    protected void freshCacheCanBridgeOutageButExpiredCacheFailsClosed() {
        publish(firstVersion());
        StepVerifier.create(resolver().resolve(locator(), policy())).expectNextCount(1).verifyComplete();
        setUnavailable(true);
        StepVerifier.create(resolver().resolve(locator(), policy())).expectNextCount(1).verifyComplete();
        advance(policy().getMaxCacheAge().plusMillis(1));
        StepVerifier.create(resolver().resolve(locator(), policy()))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.PROVIDER_UNAVAILABLE))
                .verify();
    }

    @Test
    protected void invalidationDuringOutageFailsClosed() {
        publish(firstVersion());
        StepVerifier.create(resolver().resolve(locator(), policy())).expectNextCount(1).verifyComplete();
        setUnavailable(true);
        StepVerifier.create(resolver().invalidate(locator(), policy())).verifyComplete();
        StepVerifier.create(resolver().resolve(locator(), policy()))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.PROVIDER_UNAVAILABLE))
                .verify();
    }

    @Test
    protected void exactVersionNeverFallsBackToCurrent() {
        publish(firstVersion());
        StepVerifier.create(resolver().resolveVersion(locator(), secondVersion(), policy()))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.VERSION_NOT_FOUND))
                .verify();
    }

    @Test
    protected void crossTenantAndConnectionPoliciesFailClosed() {
        publish(firstVersion());
        final SecretPolicy otherTenant = new SecretPolicy("other-tenant", policy().getConnectionId(),
                policy().getMaxCacheAge());
        final SecretPolicy otherConnection = new SecretPolicy(policy().getTenantId(), "other-connection",
                policy().getMaxCacheAge());
        for (SecretPolicy wrong : new SecretPolicy[]{otherTenant, otherConnection}) {
            StepVerifier.create(resolver().resolve(locator(), wrong))
                    .expectErrorMatches(error -> hasReason(error, SecretFailureReason.POLICY_MISMATCH))
                    .verify();
            StepVerifier.create(resolver().resolveVersion(locator(), firstVersion(), wrong))
                    .expectErrorMatches(error -> hasReason(error, SecretFailureReason.POLICY_MISMATCH))
                    .verify();
        }
    }

    @Test
    protected void sameSecretNameInAnotherTenantDoesNotResolve() {
        publish(firstVersion());
        final SecretLocator other = new SecretLocator("other-tenant", locator().getConnectionId(),
                locator().getSecretId());
        final SecretPolicy otherPolicy = new SecretPolicy("other-tenant", policy().getConnectionId(),
                policy().getMaxCacheAge());
        StepVerifier.create(resolver().resolve(other, otherPolicy))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.NOT_FOUND))
                .verify();
    }

    @Test
    protected void diagnosticsNeverExposeCoordinatesOrVersion() {
        publish(firstVersion());
        final SecretReference reference = new SecretReference(locator(), firstVersion());
        Assertions.assertFalse(reference.toString().contains(firstVersion()));
        Assertions.assertFalse(reference.toString().contains(locator().getSecretId()));
        Assertions.assertFalse(locator().toString().contains(locator().getSecretId()));
        Assertions.assertFalse(policy().toString().contains(policy().getTenantId()));
        StepVerifier.create(resolver().resolveVersion(locator(), secondVersion(), policy()))
                .expectErrorMatches(error -> hasReason(error, SecretFailureReason.VERSION_NOT_FOUND) &&
                        !error.getMessage().contains(secondVersion()) &&
                        !error.getMessage().contains(locator().getSecretId()))
                .verify();
    }

    @Test
    protected void cancellationBeforeDemandStartsNoResolverWork() {
        publish(firstVersion());
        final long before = workCount();
        StepVerifier.create(resolver().resolve(locator(), policy()), 0)
                .thenCancel()
                .verify();
        Assertions.assertEquals(before, workCount());
    }

    private static boolean hasReason(final Throwable error, final SecretFailureReason reason) {
        return error instanceof SecretAccessException &&
                ((SecretAccessException) error).getReason() == reason;
    }
}
