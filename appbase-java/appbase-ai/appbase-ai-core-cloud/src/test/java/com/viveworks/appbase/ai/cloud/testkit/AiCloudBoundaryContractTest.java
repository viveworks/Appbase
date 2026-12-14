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

package com.viveworks.appbase.ai.cloud.testkit;

import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

/**
 * Shared, provider-neutral contract every Bedrock/Vertex AI/Azure OpenAI leaf's {@link ChatModel}
 * must pass, regardless of provider (Plan N01: "shared provider fixtures"), published here as
 * this module's {@code tests} classifier jar so no leaf has to copy it -- mirroring
 * {@code appbase-client-cloud-core}'s own {@code CloudClientFactoryContractTest} one layer up.
 *
 * <p>Proves the leaf obtains its client only through the injected {@link AiCloudClientScope}
 * (the subclass builds its model from a scope this class controls, never from raw credentials)
 * and that a Cloud-layer client-acquisition failure surfaces to the caller as a secret-safe
 * {@link ChatProviderException}, never as the raw {@link CloudClientException} or any message
 * carrying the originating cause's text.
 *
 * @author Navaneeth Mysore G
 * @param <T> the provider client type the leaf under test acquires
 * @since 2.0.0
 */
public abstract class AiCloudBoundaryContractTest<T> {

    /** Planted in the simulated failure's cause; must never reach the surfaced failure. */
    protected static final String PLANTED_SECRET =
            "ai-cloud-boundary-contract-test-planted-secret-4f2b7c";

    /**
     * @return a reference the leaf under test accepts
     */
    protected abstract CloudCredentialReference reference();

    /**
     * Builds the leaf's {@link ChatModel}, wired to {@code scope} and nothing else -- no
     * additional credential or client construction outside {@code scope}.
     *
     * @param scope the only client-acquisition path the built model may use
     * @return the leaf's model
     */
    protected abstract ChatModel modelFor(AiCloudClientScope<T> scope);

    /**
     * @return a valid request the leaf under test accepts
     */
    protected abstract ChatRequest sampleRequest();

    @Test
    void aClientAcquisitionFailureSurfacesAsASecretSafeChatProviderException() {
        assertClientAcquisitionFailureIsTranslated(buildModelOverAFailingFactory());
    }

    /**
     * Exposed so a mutation test can invoke this exact assertion directly against a
     * deliberately-leaky fixture's model and observe it fail -- proving the shared assertion
     * itself rejects the mutation, not merely that this class's own {@code @Test} does.
     *
     * @param model a model whose {@link ChatModel#complete} is expected to fail from a
     *              client-acquisition failure
     */
    public final void assertClientAcquisitionFailureIsTranslated(final ChatModel model) {
        StepVerifier.create(model.complete(sampleRequest()))
                .expectErrorSatisfies(throwable -> {
                    Assertions.assertInstanceOf(ChatProviderException.class, throwable,
                            "a Cloud client-acquisition failure must surface as a " +
                                    "ChatProviderException, not the raw Cloud failure: " + throwable);
                    final String chain = renderFullCauseChain(throwable);
                    Assertions.assertFalse(chain.contains(PLANTED_SECRET),
                            "the planted secret leaked into the surfaced failure's cause chain: " + chain);
                })
                .verify();
    }

    /**
     * Builds a model wired to a scope whose {@link CloudClientFactory} always fails, the cause
     * carrying {@link #PLANTED_SECRET}.
     *
     * @return a model guaranteed to fail on client acquisition
     */
    public final ChatModel buildModelOverAFailingFactory() {
        final CloudClientFactory<T> failingFactory = credentialReference -> {
            throw CloudClientException.forOperation(
                    "acquire", credentialReference, new RuntimeException(PLANTED_SECRET));
        };
        return modelFor(new AiCloudClientScope<>(failingFactory, reference()));
    }

    /** Walks the full cause chain (bounded, to tolerate an accidental cycle) into one string. */
    private static String renderFullCauseChain(final Throwable throwable) {
        final StringBuilder rendered = new StringBuilder();
        Throwable current = throwable;
        int hops = 0;
        while (current != null && hops < 16) {
            rendered.append(current);
            if (current.getMessage() != null) {
                rendered.append('|').append(current.getMessage());
            }
            rendered.append(';');
            current = current.getCause();
            hops++;
        }
        return rendered.toString();
    }
}
