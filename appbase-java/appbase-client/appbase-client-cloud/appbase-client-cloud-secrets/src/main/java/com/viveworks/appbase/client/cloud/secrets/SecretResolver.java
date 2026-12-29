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

import reactor.core.publisher.Mono;

/**
 * Provider-neutral reactive resolution of versioned secret references, never secret material.
 * Implementations perform provider I/O asynchronously and honor the exact policy scope.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface SecretResolver {

    /**
     * Returns the current versioned reference within the bounded cache policy.
     *
     * @param locator exact tenant/connection/secret selector
     * @param policy exact admission and cache policy
     * @return a reference only, or a sanitized failure
     */
    Mono<SecretReference> resolve(SecretLocator locator, SecretPolicy policy);

    /**
     * Returns one exact versioned reference without falling back to the current version.
     *
     * @param locator exact tenant/connection/secret selector
     * @param versionId exact version identifier
     * @param policy exact admission and cache policy
     * @return a reference only, or a sanitized failure
     */
    Mono<SecretReference> resolveVersion(SecretLocator locator, String versionId, SecretPolicy policy);

    /**
     * Invalidates the local current-reference cache for one exact scope.
     *
     * @param locator exact tenant/connection/secret selector
     * @param policy exact admission and cache policy
     * @return completion after the cache entry is invalidated
     */
    Mono<Void> invalidate(SecretLocator locator, SecretPolicy policy);
}
