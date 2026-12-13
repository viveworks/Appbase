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

/**
 * Turns an opaque {@link CloudCredentialReference} into the real {@link CloudCredential} it
 * points at. Each cloud provider leaf (AWS/GCP/Azure) implements exactly one of these per
 * credential source it supports (secrets manager, instance profile, service-account file, ...);
 * {@code appbase-client-cloud-core} itself ships no provider-backed implementation (it has no
 * provider SDK dependency), only {@link InMemoryCloudCredentialResolver} for neutral-fake tests.
 *
 * @author Navaneeth Mysore G
 * @param <C> the provider-specific credential type this resolver produces
 * @since 2.0.0
 */
public interface CloudCredentialResolver<C> {
    /**
     * Resolve {@code reference} to its real credential material.
     *
     * @param reference the opaque pointer to resolve
     * @return the resolved {@link CloudCredential}, never {@code null}
     * @throws com.viveworks.appbase.client.cloud.core.error.CloudClientException if {@code reference} cannot be resolved
     */
    CloudCredential<C> resolve(CloudCredentialReference reference);
}
