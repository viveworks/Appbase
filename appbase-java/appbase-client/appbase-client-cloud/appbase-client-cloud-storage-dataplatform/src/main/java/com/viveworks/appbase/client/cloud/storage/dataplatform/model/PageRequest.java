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

package com.viveworks.appbase.client.cloud.storage.dataplatform.model;

import java.util.Optional;

/**
 * Bounded page request with caller context.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param pageSize maximum rows requested
 * @param token optional opaque continuation token
 * @param principalId caller principal identity
 * @param configurationId data-platform configuration identity
 * @since 2.0.0
 */
public record PageRequest(
        int pageSize,
        Optional<PageToken> token,
        String principalId,
        String configurationId) {
    public PageRequest {
        if (pageSize < 1 || pageSize > 10_000 || token == null || principalId == null || configurationId == null) {
            throw new IllegalArgumentException("page size must be 1..10000 and context must be present");
        }
    }
}
