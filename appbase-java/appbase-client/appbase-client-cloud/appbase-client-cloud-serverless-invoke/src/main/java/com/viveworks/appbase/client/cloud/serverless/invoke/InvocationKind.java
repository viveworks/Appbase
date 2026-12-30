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

/**
 * The invocation surface a {@link FunctionRef} targets. Deliberately narrow (Spec "Boundaries"):
 * supported kinds are exactly the ones this epic's leaves implement, so an unsupported surface --
 * a GCP event-triggered function, an Azure non-HTTP {@code /admin/functions} invocation or master
 * key, an AWS resource that is not a direct SDK target -- fails {@link FunctionRef} construction
 * instead of being silently accepted and failing later, deep inside a leaf.
 *
 * <p>{@link #supportedFor} is the one place that encodes which kind each {@link CloudProvider}
 * supports today; a provider gaining a second supported kind later is a deliberate, reviewed
 * change to that one method, not a scan across every caller.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum InvocationKind {
    /** AWS Lambda: direct SDK invocation (request-response or event mode is a leaf-level detail). */
    DIRECT,
    /** Google Cloud Functions / Azure Functions: authenticated HTTP-triggered functions only. */
    HTTP_TRIGGERED;

    /**
     * The one {@link InvocationKind} {@code provider} supports in this epic's narrowed scope.
     *
     * @param provider the provider to look up
     * @return the supported kind for {@code provider}
     * @throws IllegalArgumentException if {@code provider} has no entry here (unreachable for
     *         every {@link CloudProvider} value defined today)
     */
    public static InvocationKind supportedFor(final CloudProvider provider) {
        switch (provider) {
            case AWS:
                return DIRECT;
            case GCP:
            case AZURE:
                return HTTP_TRIGGERED;
            default:
                throw new IllegalArgumentException("no supported InvocationKind for provider " + provider);
        }
    }
}
