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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.core.util.AppbaseUtil;

import java.util.Objects;

/**
 * A provider-neutral pointer to one remote function to invoke (merged Plan: "{@code FunctionRef}
 * carries a neutral provider and invocation-kind discriminator plus a validated provider
 * selector, never an SDK type"). {@code selector} is a leaf-opaque identifier at this layer --
 * N01 validates only its shape ({@link SafeIdentifiers}); a leaf's own real routing semantics
 * (AWS account/region/function name and VERSION-vs-mutable-ALIAS qualifier; GCP URL/location/
 * revision; Azure app/slot/route) are that leaf's own task (N02-N04), not this type's.
 *
 * <p>Construction fails closed on an unsupported (provider, kind) pair via {@link
 * InvocationKind#supportedFor}: a GCP/Azure event-triggered or admin/master-key target, or any
 * AWS kind other than {@link InvocationKind#DIRECT}, never becomes a constructible {@code
 * FunctionRef} at all (Spec "Boundaries": "GCP event triggers and Azure non-HTTP ... invocation
 * are rejected until separately designed").
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class FunctionRef {

    private final CloudProvider provider;
    private final InvocationKind invocationKind;
    private final String selector;

    /**
     * Constructs a {@link FunctionRef} for {@code provider}/{@code invocationKind}/{@code selector}.
     *
     * @param provider the target cloud provider
     * @param invocationKind must equal {@link InvocationKind#supportedFor(CloudProvider)} for {@code provider}
     * @param selector a {@link SafeIdentifiers#SAFE_IDENTIFIER}-shaped, leaf-opaque function identifier
     * @throws IllegalArgumentException if {@code invocationKind} is not the one {@code provider} supports,
     *         or {@code selector} does not match {@link SafeIdentifiers#SAFE_IDENTIFIER}
     */
    public FunctionRef(final CloudProvider provider, final InvocationKind invocationKind, final String selector) {
        this.provider = AppbaseUtil.notNull(provider, "provider");
        this.invocationKind = AppbaseUtil.notNull(invocationKind, "invocationKind");
        if (InvocationKind.supportedFor(provider) != invocationKind) {
            throw new IllegalArgumentException(
                    "unsupported invocation kind " + invocationKind + " for provider " + provider +
                            "; this epic only supports " + InvocationKind.supportedFor(provider) + " for " + provider);
        }
        this.selector = SafeIdentifiers.require(selector, "selector");
    }

    public CloudProvider getProvider() {
        return provider;
    }

    public InvocationKind getInvocationKind() {
        return invocationKind;
    }

    public String getSelector() {
        return selector;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof FunctionRef)) {
            return false;
        }
        final FunctionRef that = (FunctionRef) o;
        return provider == that.provider &&
                invocationKind == that.invocationKind &&
                selector.equals(that.selector);
    }

    @Override
    public int hashCode() {
        return Objects.hash(provider, invocationKind, selector);
    }

    /** Safe to print/log unmasked: none of the three fields is, or carries, a credential or payload value. */
    @Override
    public String toString() {
        return "FunctionRef{" +
                "provider=" + provider +
                ", invocationKind=" + invocationKind +
                ", selector='" + selector + '\'' +
                '}';
    }
}
