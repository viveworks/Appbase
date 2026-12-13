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

package com.viveworks.appbase.client.cloud.core.client;

import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.function.Function;

/**
 * A {@link CloudClientFactory} backed by a plain {@link Function}, for a concern's neutral-fake
 * step (Plan: "each concern starts with a neutral fake and shared contract") before a real
 * AWS/GCP/Azure leaf exists, and for the shared contract test kit's own fixtures. Each call
 * invokes {@code builder} fresh -- it never caches or reuses an instance across references, so
 * it always satisfies {@link com.viveworks.appbase.client.cloud.core.testkit.CloudClientFactoryContractTest}'s
 * per-reference-independence check by construction.
 *
 * @author Navaneeth Mysore G
 * @param <T> the client type this factory builds
 * @since 2.0.0
 */
public final class NeutralCloudClientFactory<T> implements CloudClientFactory<T> {

    private final Function<CloudCredentialReference, T> builder;

    public NeutralCloudClientFactory(final Function<CloudCredentialReference, T> builder) {
        this.builder = AppbaseUtil.notNull(builder, "builder");
    }

    @Override
    public T createClient(final CloudCredentialReference credentialReference) {
        AppbaseUtil.notNull(credentialReference, "credentialReference");
        return builder.apply(credentialReference);
    }
}
