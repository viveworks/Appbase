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

package com.viveworks.appbase.security.kms;

import com.viveworks.appbase.core.service.configuration.AppbaseManagedServiceConfiguration;

/**
 * Neutral provider retry/timeout configuration shared by {@link KeyManagementService} and
 * {@code ReactiveKeyManagementService}. Provider-identity, authorization, and audit-detail settings
 * extend this contract when the AWS/GCP/Azure leaves (N03) and the Cloud credential/audit integration
 * (N04) land; this amendment covers only what N01-N02 can already back with real behavior:
 * {@link #getProviderRetryAttempts()} drives {@code DefaultKeyManagementService}'s own retry loop
 * directly, and {@link #getProviderTimeoutMillis()} is the bound a leaf's provider-client construction
 * (N03) consumes, since only the leaf's native SDK client can actually enforce a transport timeout.
 *
 * @author Claude
 * @since 1.0.0
 */
public interface KeyManagementServiceConfiguration extends AppbaseManagedServiceConfiguration {
    /**
     * Upper bound a provider leaf's native client configures for a single transport call.
     * @return the provider call timeout, in milliseconds
     */
    long getProviderTimeoutMillis();

    /**
     * How many times a provider transport call is retried after a {@link KmsErrorCode#PROVIDER_FAILURE}.
     * @return the retry attempt count; {@code 0} disables retry
     */
    int getProviderRetryAttempts();
}
