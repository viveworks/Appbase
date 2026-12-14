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
import com.viveworks.appbase.ai.cloud.AiCloudCallDeadline;
import com.viveworks.appbase.ai.cloud.AiCloudClientScope;
import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Publisher;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Shared, provider-neutral contract every Bedrock/Vertex AI/Azure OpenAI leaf's {@link ChatModel}
 * must pass, regardless of provider (Plan N01: "shared provider fixtures"), published here as
 * this module's {@code tests} classifier jar so no leaf has to copy it -- mirroring
 * {@code appbase-client-cloud-core}'s own {@code CloudClientFactoryContractTest} one layer up.
 *
 * <p>Proves, for both {@link ChatModel#complete} and {@link ChatModel#stream}: the leaf actually
 * obtains its client through the injected {@link AiCloudClientScope}'s factory (observed via an
 * invocation counter, not just inferred from the outcome -- round-1 review finding H2: without
 * this, a model that ignores {@code scope} and fabricates its own {@link ChatProviderException}
 * would otherwise pass); a Cloud-layer failure surfaces as a secret-safe
 * {@link ChatProviderException}, never the raw {@link CloudClientException} or any message
 * carrying the originating cause's text, whether that failure happens synchronously during
 * client acquisition or asynchronously/mid-stream during the call itself; and a call that never
 * completes is bounded by the leaf's own configured {@link AiCloudCallDeadline} and actually
 * cancels the upstream call, not merely times out locally.
 *
 * @author Navaneeth Mysore G
 * @param <T> the provider client type the leaf under test acquires
 * @since 2.0.0
 */
public abstract class AiCloudBoundaryContractTest<T> {

    /** Planted in a simulated failure's cause; must never reach the surfaced failure. */
    protected static final String PLANTED_SECRET =
            "ai-cloud-boundary-contract-test-planted-secret-4f2b7c";

    private final AtomicInteger failingFactoryInvocations = new AtomicInteger();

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

    /**
     * @return the {@link AiCloudCallDeadline} the leaf under test applies around its call --
     *         used to bound how long {@link #hangingCallProbe()}'s virtual-time test waits
     */
    protected abstract AiCloudCallDeadline deadline();

    /**
     * Builds a model whose client acquisition succeeds, but whose subsequent call (not the
     * acquisition itself) asynchronously signals a {@link CloudClientException} carrying
     * {@link #PLANTED_SECRET} -- round-1 review finding H1: a leaf that only guards the
     * synchronous acquisition call misses exactly this failure.
     *
     * @return a model guaranteed to fail during the call, not during acquisition
     */
    public abstract ChatModel modelOverAnAsynchronouslyFailingCall();

    /**
     * Builds a probe whose model is wired over BOTH {@code complete()} and {@code stream()}
     * never completing, paired with whether either call was actually cancelled -- round-1
     * review finding H2: without this, a leaf that never applies {@link AiCloudCallDeadline}
     * around its real call would otherwise pass the contract. The two call styles are asserted
     * separately below (round-2 review finding H1): a leaf that applies the deadline to
     * {@code complete()} but omits it from {@code stream()} must still fail.
     *
     * @return a hanging-call probe
     */
    protected abstract HangingCallProbe hangingCallProbe();

    @Test
    void aClientAcquisitionFailureSurfacesAsASecretSafeChatProviderExceptionAndScopeIsActuallyUsed() {
        final ChatModel model = buildModelOverAFailingFactory();
        assertFailureTranslated(model.complete(sampleRequest()));
        Assertions.assertTrue(failingFactoryInvocations.get() > 0,
                "the injected factory was never invoked -- the model under test did not actually " +
                        "use the supplied scope to acquire a client on complete()");
    }

    @Test
    void theSameClientAcquisitionFailureSurfacesOnStreamTooAndScopeIsActuallyUsed() {
        final ChatModel model = buildModelOverAFailingFactory();
        assertFailureTranslated(model.stream(sampleRequest()));
        Assertions.assertTrue(failingFactoryInvocations.get() > 0,
                "the injected factory was never invoked -- the model under test did not actually " +
                        "use the supplied scope to acquire a client on stream()");
    }

    @Test
    void anAsynchronousCallFailureDuringCompleteSurfacesAsASecretSafeChatProviderException() {
        assertFailureTranslated(modelOverAnAsynchronouslyFailingCall().complete(sampleRequest()));
    }

    @Test
    void anAsynchronousCallFailureDuringStreamSurfacesAsASecretSafeChatProviderException() {
        assertFailureTranslated(modelOverAnAsynchronouslyFailingCall().stream(sampleRequest()));
    }

    @Test
    void aCallThatNeverCompletesIsBoundedByTheConfiguredDeadlineAndCancelsUpstream() {
        final HangingCallProbe probe = hangingCallProbe();
        assertHangingPublisherIsBoundedAndCancelled(
                () -> probe.model().complete(sampleRequest()), probe.cancelled(), "complete()");
    }

    @Test
    void aStreamThatNeverCompletesIsBoundedByTheConfiguredDeadlineAndCancelsUpstream() {
        final HangingCallProbe probe = hangingCallProbe();
        assertHangingPublisherIsBoundedAndCancelled(
                () -> probe.model().stream(sampleRequest()), probe.cancelled(), "stream()");
    }

    /**
     * Asserts a never-completing {@code publisherSupplier} is bounded by {@link #deadline()} and
     * actually cancels {@code cancelled}'s underlying source. Exposed so a mutation test can
     * invoke this directly against a leaf that bounds one call style but not the other --
     * round-2 review finding H1: the two call styles must be asserted independently, since a
     * leaf can apply {@link AiCloudCallDeadline} to {@code complete()} and omit it from
     * {@code stream()} (or vice versa) and still pass a test that only ever exercised one.
     *
     * @param publisherSupplier builds a fresh never-completing {@code complete()}/{@code stream()}
     *                          call each time it is subscribed
     * @param cancelled flips to {@code true} when the underlying never-completing call is
     *                  cancelled
     * @param callStyleForMessage {@code "complete()"} or {@code "stream()"}, for the failure
     *                            message only
     */
    public final void assertHangingPublisherIsBoundedAndCancelled(
            final Supplier<? extends Publisher<?>> publisherSupplier,
            final AtomicBoolean cancelled,
            final String callStyleForMessage)
    {
        StepVerifier.withVirtualTime(publisherSupplier)
                .expectSubscription()
                .thenAwait(deadline().timeout().plus(Duration.ofSeconds(1)))
                .expectError()
                .verify(Duration.ofSeconds(5));
        Assertions.assertTrue(cancelled.get(),
                "the leaf's underlying " + callStyleForMessage + " call was never cancelled -- " +
                        "its configured AiCloudCallDeadline was not actually applied around it");
    }

    /**
     * Asserts {@code publisher} fails with a secret-safe {@link ChatProviderException}, whether
     * it is a {@code Mono} ({@code complete}) or a {@code Flux} ({@code stream}). Exposed so a
     * mutation test can invoke this exact assertion directly against a deliberately-leaky
     * fixture's model and observe it fail -- proving the shared assertion itself rejects the
     * mutation, not merely that this class's own {@code @Test} methods do.
     *
     * @param publisher a {@code complete}/{@code stream} call expected to fail from a Cloud-layer
     *                  failure
     */
    public final void assertFailureTranslated(final Publisher<?> publisher) {
        StepVerifier.create(publisher)
                .expectErrorSatisfies(throwable -> {
                    Assertions.assertInstanceOf(ChatProviderException.class, throwable,
                            "a Cloud-layer failure must surface as a ChatProviderException, not " +
                                    "the raw Cloud failure: " + throwable);
                    final String chain = renderFullCauseChain(throwable);
                    Assertions.assertFalse(chain.contains(PLANTED_SECRET),
                            "the planted secret leaked into the surfaced failure's cause chain: " + chain);
                })
                .verify();
    }

    /**
     * Builds a model wired to a scope whose {@link CloudClientFactory} always fails during
     * acquisition, the cause carrying {@link #PLANTED_SECRET}. Each invocation of the factory
     * increments this instance's invocation counter, checked by the two acquisition-failure
     * tests above.
     *
     * @return a model guaranteed to fail on client acquisition
     */
    public final ChatModel buildModelOverAFailingFactory() {
        final CloudClientFactory<T> failingFactory = credentialReference -> {
            failingFactoryInvocations.incrementAndGet();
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

    /**
     * A model wired over a call that never completes, paired with whether that call was
     * actually cancelled -- the subclass's fixture is responsible for flipping
     * {@code cancelled} to {@code true} from a {@code doOnCancel} on the exact publisher its
     * model awaits.
     *
     * @param model the model under test, wired over a never-completing call
     * @param cancelled flips to {@code true} the moment the underlying never-completing call is
     *                  cancelled
     */
    public record HangingCallProbe(ChatModel model, AtomicBoolean cancelled) {

        /**
         * @return whether the underlying never-completing call was cancelled
         */
        public boolean wasCancelled() {
            return cancelled.get();
        }
    }
}
