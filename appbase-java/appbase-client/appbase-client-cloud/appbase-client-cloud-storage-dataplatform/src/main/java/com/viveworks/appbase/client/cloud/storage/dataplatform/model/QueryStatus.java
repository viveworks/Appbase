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
 * Sanitized remote status; provider messages are intentionally absent.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param queryId provider-neutral query identity
 * @param state current lifecycle state
 * @param errorCode sanitized optional error code
 * @since 2.0.0
 */
public record QueryStatus(QueryId queryId, QueryState state, Optional<String> errorCode) {
    public QueryStatus {
        if (queryId == null || state == null || errorCode == null ||
                errorCode.filter(value -> !value.matches("[A-Z0-9_]{1,64}")).isPresent())
        {
            throw new IllegalArgumentException("status requires an id, state, and sanitized optional error code");
        }
    }
}
