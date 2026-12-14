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

package com.viveworks.appbase.client.cloud.core.identity;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;

/**
 * Thrown by {@link CloudCredentialReferenceResolver}. Same sanctioned-construction contract as
 * its parent {@link CloudClientException} (free-text constructor is {@code protected}; only the
 * named static factories below are public) -- {@code protected} is reachable here because this
 * class is itself a subclass, even though it lives in a different package.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public class CloudIdentityResolutionException extends CloudClientException {

    private static final long serialVersionUID = 1L;

    protected CloudIdentityResolutionException(final String message) {
        super(message);
    }

    /**
     * No candidate was configured at any precedence level for the expected provider/tenant.
     *
     * @param expectedProvider the provider the caller required a reference for
     * @param expectedTenantId the tenant id the caller required a reference for
     * @return a new {@link CloudIdentityResolutionException}
     */
    public static CloudIdentityResolutionException noCandidateConfigured(
            final CloudProvider expectedProvider, final String expectedTenantId)
    {
        return new CloudIdentityResolutionException(
                "No CloudCredentialReference configured at any CloudIdentityPrecedence level for provider=" +
                        expectedProvider + ", tenantId=" + expectedTenantId);
    }

    /**
     * Fails closed rather than silently skipping to the next precedence level: a candidate
     * configured for the wrong tenant or provider at ANY level indicates the caller's own
     * candidate map was built incorrectly, which is itself worth surfacing, not papering over.
     *
     * @param level the precedence level whose configured candidate did not match
     * @param expectedProvider the provider the caller required a reference for
     * @param expectedTenantId the tenant id the caller required a reference for
     * @return a new {@link CloudIdentityResolutionException}
     */
    public static CloudIdentityResolutionException candidateMismatch(
            final CloudIdentityPrecedence level, final CloudProvider expectedProvider, final String expectedTenantId)
    {
        return new CloudIdentityResolutionException(
                "CloudCredentialReference configured at precedence level " + level +
                        " does not match the expected provider=" + expectedProvider +
                        ", tenantId=" + expectedTenantId + " -- refusing to resolve rather than silently substitute");
    }
}
