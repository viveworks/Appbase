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

package com.viveworks.appbase.client.cloud.identity.testkit;

import com.viveworks.appbase.client.cloud.identity.IdentityPolicy;
import com.viveworks.appbase.client.cloud.identity.IdentityToken;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationException;
import com.viveworks.appbase.client.cloud.identity.IdentityValidationFailureReason;
import com.viveworks.appbase.client.cloud.identity.IdentityValidator;
import com.viveworks.appbase.client.cloud.identity.ValidatedIdentity;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * Shared behavioral suite every neutral/provider identity validator must extend unchanged.
 *
 * @author Navaneeth Mysore G
 */
public abstract class IdentityValidatorContractTest {

    protected abstract IdentityValidator validator();

    protected abstract IdentityPolicy policy();

    protected abstract IdentityToken successfulToken();

    protected abstract ValidatedIdentity expectedIdentity();

    protected abstract IdentityToken tokenFailingWith(IdentityValidationFailureReason reason);

    @Test
    void validatesTheSuccessfulFixture() {
        StepVerifier.create(validator().validate(successfulToken(), policy()))
                .expectNext(expectedIdentity())
                .verifyComplete();
    }

    @Test
    void returnsStableSanitizedFailuresForEveryContractReason() {
        for (IdentityValidationFailureReason reason : IdentityValidationFailureReason.values()) {
            StepVerifier.create(validator().validate(tokenFailingWith(reason), policy()))
                    .expectErrorMatches(failure -> failure instanceof IdentityValidationException &&
                            ((IdentityValidationException) failure).getReason() == reason)
                    .verify();
        }
    }

    @Test
    void isDeferredAndCancellationDoesNotRunValidation() {
        final IdentityValidator selected = validator();
        final long before;
        if (selected instanceof com.viveworks.appbase.client.cloud.identity.InMemoryIdentityValidator) {
            final com.viveworks.appbase.client.cloud.identity.InMemoryIdentityValidator fake =
                    (com.viveworks.appbase.client.cloud.identity.InMemoryIdentityValidator) selected;
            before = fake.getValidationCount();
        } else {
            before = -1L;
        }
        StepVerifier.create(selected.validate(successfulToken(), policy()), 0)
                .thenCancel()
                .verify();
        if (selected instanceof com.viveworks.appbase.client.cloud.identity.InMemoryIdentityValidator) {
            final com.viveworks.appbase.client.cloud.identity.InMemoryIdentityValidator fake =
                    (com.viveworks.appbase.client.cloud.identity.InMemoryIdentityValidator) selected;
            Assertions.assertEquals(before, fake.getValidationCount());
        }
    }
}
