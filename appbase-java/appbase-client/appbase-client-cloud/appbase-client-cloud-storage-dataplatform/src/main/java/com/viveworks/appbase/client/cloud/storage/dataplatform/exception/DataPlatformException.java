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

package com.viveworks.appbase.client.cloud.storage.dataplatform.exception;

import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryId;

import java.util.Optional;

/**
 * Sanitized typed failure; raw provider messages and values are never retained.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public class DataPlatformException extends RuntimeException {
    /**
     * Stable sanitized failure categories.
     *
     * @author Navaneeth Mysore G
     * @since 2.0.0
     */
    public enum Code {
        STATEMENT_REJECTED,
        PARAMETER_BINDING,
        VALUE_MAPPING,
        PAGINATION_CONTEXT,
        REMOTE_FAILURE,
        OUTCOME_UNKNOWN
    }

    private final Code code;
    private final Optional<QueryId> queryId;

    public DataPlatformException(final Code code, final Optional<QueryId> queryId) {
        super(code.name());
        if (code == null || queryId == null) { throw new IllegalArgumentException("code and queryId are required"); }
        this.code = code;
        this.queryId = queryId;
    }

    public Code getCode() { return code; }
    public Optional<QueryId> getQueryId() { return queryId; }
}
