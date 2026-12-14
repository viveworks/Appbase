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

/**
 * Builds a provider-specific client instance for one {@link CloudCredentialReference}. One
 * concrete implementation per (provider, concern) pair -- never one mega {@code CloudProvider}
 * interface spanning every concern (architecture doc §2.1's own "no mega-CloudProvider
 * abstraction" rule, which this factory shape exists to make easy to follow).
 *
 * <p>{@code createClient} is called once per logical client a caller needs and is expected to
 * return an INDEPENDENT instance per distinct reference -- never a single mutable client shared
 * across tenants/providers behind the caller's back (the "mutable SDK-client leakage" the N01
 * AC names). {@link com.viveworks.appbase.client.cloud.core.testkit.CloudClientFactoryContractTest}
 * is the shared test proving a given implementation actually holds to this.
 *
 * <p>Deliberately NOT {@code AppbaseFactory<T>} (that contract is zero-argument/singleton-
 * shaped, e.g. {@code AwsSdkCredentialsProviderFactory}): a cloud client factory is inherently
 * parameterized by WHICH tenant/credential it is building for, so it needs its own one-argument
 * shape instead.
 *
 * @author Navaneeth Mysore G
 * @param <T> the provider client type this factory builds
 * @since 2.0.0
 */
public interface CloudClientFactory<T> {
    /**
     * Build (or otherwise obtain) a client for {@code credentialReference}.
     *
     * @param credentialReference identifies which tenant/provider/concern to build for
     * @return a client instance independent of any other reference's
     */
    T createClient(CloudCredentialReference credentialReference);
}
