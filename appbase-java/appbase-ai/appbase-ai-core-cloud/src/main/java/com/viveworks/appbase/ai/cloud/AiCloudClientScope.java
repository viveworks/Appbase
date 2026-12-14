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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.core.util.AppbaseUtil;

/**
 * The one way a Bedrock/Vertex AI/Azure OpenAI leaf (N02-N04) is allowed to obtain a provider
 * SDK client: through an injected {@link CloudClientFactory} bound to one
 * {@link CloudCredentialReference}, never by reading environment credentials or constructing a
 * raw SDK client itself (Spec AC1/AC3; Plan N01: "each leaf receives an injected, tenant-scoped
 * Cloud client factory; it cannot read environment credentials, construct raw SDK clients, or
 * define retry policy").
 *
 * <p>A leaf's {@code ChatModel} implementation holds exactly one {@code AiCloudClientScope}
 * (constructed once, at wiring time, for one tenant/provider/concern) and calls
 * {@link #acquireClient()} once per {@code complete}/{@code stream} invocation -- never caching
 * the result across calls -- so each call gets an independent client instance, honoring
 * {@link CloudClientFactory}'s own per-reference-independence contract
 * (verified transitively by {@link com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest}).
 *
 * @author Navaneeth Mysore G
 * @param <T> the provider SDK client type this scope acquires
 * @since 2.0.0
 */
public final class AiCloudClientScope<T> {

    private final CloudClientFactory<T> factory;
    private final CloudCredentialReference reference;

    public AiCloudClientScope(final CloudClientFactory<T> factory, final CloudCredentialReference reference) {
        this.factory = AppbaseUtil.notNull(factory, "factory");
        this.reference = AppbaseUtil.notNull(reference, "reference");
    }

    /**
     * Returns the tenant/provider/concern reference this scope is bound to -- secret-free by
     * {@link CloudCredentialReference}'s own structural guarantee, safe to log or tag telemetry
     * with directly.
     *
     * @return the bound credential reference
     */
    public CloudCredentialReference reference() {
        return reference;
    }

    /**
     * Acquires a fresh, independent provider client for this scope's reference. Call once per
     * operation; never cache the result across calls or share it across references.
     *
     * @return an independent client instance
     */
    public T acquireClient() {
        return factory.createClient(reference);
    }
}
