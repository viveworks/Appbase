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

/**
 * Provider-neutral query identity.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param value opaque provider-neutral identity value
 * @since 2.0.0
 */
public record QueryId(String value) {
    public QueryId {
        if (value == null || value.isBlank() || value.length() > 256) {
            throw new IllegalArgumentException("query id must be non-blank and at most 256 characters");
        }
    }
}
