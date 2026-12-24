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
 * Opaque continuation bound to query, principal, and configuration.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class PageToken {
    private final String opaqueValue;
    private final QueryId queryId;
    private final String principalId;
    private final String configurationId;

    public PageToken(
            final String opaqueValue,
            final QueryId queryId,
            final String principalId,
            final String configurationId)
    {
        if (opaqueValue == null || opaqueValue.isBlank() || opaqueValue.length() > 4096 || queryId == null ||
                principalId == null || configurationId == null)
        {
            throw new IllegalArgumentException("opaque token and query context are required");
        }
        this.opaqueValue = opaqueValue;
        this.queryId = queryId;
        this.principalId = principalId;
        this.configurationId = configurationId;
    }

    public String getOpaqueValue() { return opaqueValue; }
    public QueryId getQueryId() { return queryId; }
    public String getPrincipalId() { return principalId; }
    public String getConfigurationId() { return configurationId; }

    @Override
    public String toString() {
        return "PageToken[redacted]";
    }
}
