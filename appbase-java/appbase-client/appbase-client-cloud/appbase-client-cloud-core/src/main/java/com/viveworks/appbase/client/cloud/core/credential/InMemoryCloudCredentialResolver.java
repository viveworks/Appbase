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

package com.viveworks.appbase.client.cloud.core.credential;

import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Neutral, Map-backed {@link CloudCredentialResolver} for the shared contract test kit and for
 * a leaf's own neutral-fake-first TDD step (Plan: "each concern starts with a neutral fake and
 * shared contract, then AWS, GCP and Azure run the identical behavioral suite"). Never wired in
 * a real deployment profile -- it resolves exactly whatever a test or a fake registered via
 * {@link #register}, nothing more, and fails closed ({@link CloudCredentialResolutionException})
 * on anything it was never told about.
 *
 * @author Navaneeth Mysore G
 * @param <C> the provider-specific credential type
 * @since 2.0.0
 */
public final class InMemoryCloudCredentialResolver<C> implements CloudCredentialResolver<C> {

    private final Map<CloudCredentialReference, C> values = new ConcurrentHashMap<>();

    /**
     * Registers {@code value} as what {@link #resolve} returns for {@code reference}.
     *
     * @param reference the reference {@link #resolve} will later be called with
     * @param value the fake/test credential value to return for it
     * @return this resolver, for chaining further registrations
     */
    public InMemoryCloudCredentialResolver<C> register(final CloudCredentialReference reference, final C value) {
        AppbaseUtil.notNull(reference, "reference");
        AppbaseUtil.notNull(value, "value");
        values.put(reference, value);
        return this;
    }

    @Override
    public CloudCredential<C> resolve(final CloudCredentialReference reference) {
        AppbaseUtil.notNull(reference, "reference");
        final C value = values.get(reference);
        if (value == null) {
            throw CloudCredentialResolutionException.notRegistered(reference);
        }
        return new CloudCredential<>(reference, value);
    }
}
