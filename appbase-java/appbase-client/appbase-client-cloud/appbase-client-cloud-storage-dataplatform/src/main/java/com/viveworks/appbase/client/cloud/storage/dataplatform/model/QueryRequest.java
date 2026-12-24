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

import java.time.Duration;
import java.util.Optional;

/**
 * Structured query submission; SQL and bindings remain separate.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param sql read-only SQL text
 * @param parameters structured named or positional bindings
 * @param principalId caller principal identity
 * @param configurationId data-platform configuration identity
 * @param deadline optional execution deadline
 * @since 2.0.0
 */
public record QueryRequest(
        String sql,
        QueryParameters parameters,
        String principalId,
        String configurationId,
        Optional<Duration> deadline) {
    public QueryRequest {
        if (sql == null || sql.isBlank() || sql.length() > 1_000_000) {
            throw new IllegalArgumentException("sql must be non-blank and at most 1000000 characters");
        }
        if (parameters == null || invalidContext(principalId) || invalidContext(configurationId) || deadline == null ||
                deadline.filter(value -> value.isZero() || value.isNegative()).isPresent())
        {
            throw new IllegalArgumentException("parameters, bounded context, and a positive optional deadline are required");
        }
    }

    private static boolean invalidContext(final String value) {
        return value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
    }

    @Override
    public String toString() {
        return "QueryRequest[sql=redacted,parameters=redacted,principalId=" + principalId +
                ",configurationId=" + configurationId + ",deadline=" + deadline + ']';
    }
}
