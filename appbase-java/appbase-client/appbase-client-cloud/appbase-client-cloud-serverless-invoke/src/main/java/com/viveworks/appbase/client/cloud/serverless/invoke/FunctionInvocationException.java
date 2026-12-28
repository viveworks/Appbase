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

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import com.viveworks.appbase.core.util.AppbaseUtil;

/**
 * Typed failure for one {@code invoke(FunctionRef, Payload)} call -- a function/transport error a
 * leaf proves happened, or a pre-dispatch failure (validation, authorization-before-lookup,
 * transport) surfaced before any provider accepted the request.
 *
 * <p>Extends {@link CloudClientException} rather than {@code CloudClientException.forOperation},
 * substituting a {@link FunctionRef} (safe to log by construction, see its own javadoc) for the
 * {@code CloudCredentialReference} that factory method requires: there is no credential reference
 * directly in scope at invoke time (credential resolution is the client factory's own concern,
 * already finished before a leaf reaches this exception's call site). The same sanitization
 * discipline applies: {@code message} never re-embeds {@code cause}'s own message, and no field
 * here holds a {@code CloudCredential} or a {@link Payload} body.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class FunctionInvocationException extends CloudClientException {

    private static final long serialVersionUID = 1L;

    private FunctionInvocationException(final String message, final Throwable cause) {
        super(message, cause);
    }

    /**
     * Builds a {@link FunctionInvocationException} naming {@code op} and {@code ref}, wrapping {@code cause}.
     *
     * @param op operation name, e.g. {@code "invoke"}, held to {@link SafeIdentifiers#SAFE_IDENTIFIER}
     * @param ref the function reference the operation ran for
     * @param cause the originating failure
     * @return a new {@link FunctionInvocationException}
     */
    public static FunctionInvocationException forFunction(final String op, final FunctionRef ref, final Throwable cause) {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(ref, "ref");
        return new FunctionInvocationException("Function invocation '" + op + "' failed for " + ref, cause);
    }
}
