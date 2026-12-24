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

package com.viveworks.appbase.client.cloud.storage.dataplatform.internal;

import com.viveworks.appbase.client.cloud.storage.dataplatform.exception.DataPlatformException;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.PageRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.PageToken;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryId;

import java.util.Optional;

/**
 * Enforces query/principal/configuration binding before provider pagination.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class PageContextValidator {
    private PageContextValidator() { }

    /**
     * Requires a continuation token to match its query and caller context.
     *
     * @param queryId expected query identity
     * @param principalId expected principal identity
     * @param configurationId expected configuration identity
     * @param request page request to validate
     * @throws DataPlatformException when any context field differs
     */
    public static void requireValid(
            final QueryId queryId,
            final String principalId,
            final String configurationId,
            final PageRequest request)
    {
        final boolean requestMismatch = !principalId.equals(request.principalId()) ||
                !configurationId.equals(request.configurationId());
        final Optional<PageToken> token = request.token();
        final boolean tokenMismatch = token.filter(value -> !queryId.equals(value.getQueryId()) ||
                !principalId.equals(value.getPrincipalId()) ||
                !configurationId.equals(value.getConfigurationId())).isPresent();
        if (requestMismatch || tokenMismatch) {
            throw new DataPlatformException(DataPlatformException.Code.PAGINATION_CONTEXT, Optional.of(queryId));
        }
    }
}
