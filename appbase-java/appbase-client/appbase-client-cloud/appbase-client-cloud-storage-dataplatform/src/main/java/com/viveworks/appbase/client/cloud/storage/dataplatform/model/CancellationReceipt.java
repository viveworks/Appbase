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
 * Remote cancellation request receipt; only the provider may report CANCELLED.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param queryId provider-neutral query identity
 * @param requestAccepted whether the provider accepted the cancellation request
 * @param state current truthful lifecycle state
 * @since 2.0.0
 */
public record CancellationReceipt(QueryId queryId, boolean requestAccepted, QueryState state) {
    public CancellationReceipt {
        if (queryId == null || state == null) { throw new IllegalArgumentException("queryId and state are required"); }
    }
}
