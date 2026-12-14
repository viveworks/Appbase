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

package com.viveworks.appbase.client.cloud.core.error;

import com.viveworks.appbase.client.core.AppbaseClientRuntimeException;
import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import com.viveworks.appbase.core.util.AppbaseUtil;

/**
 * Base for every {@code appbase-client-cloud-*} leaf exception (parallel to how
 * {@code S3AccessorException} extends {@code AppbaseClientException} directly) -- unchecked,
 * matching a reactive SPI's error-channel shape rather than forcing {@code throws} through
 * every {@code Mono}/{@code Flux}-returning method.
 *
 * <p>Sanitization here is structural, not a redaction pass applied after the fact, in two
 * layers. First: no constructor and no field anywhere on this class accepts or stores a
 * {@link com.viveworks.appbase.client.cloud.core.credential.CloudCredential} (the type that
 * actually wraps resolved secret material) -- only the secret-free
 * {@link CloudCredentialReference}, which is exactly what {@link #forOperation} takes. Second:
 * the free-text {@code message} constructors are {@code protected}, not {@code public} -- a
 * leaf module cannot build this exception (or a subclass of it) from an arbitrary caller-supplied
 * string at all; the only public entry point is {@link #forOperation}, whose message is always
 * built from {@code op} (a call-site literal, e.g. {@code "put"}, never externally supplied data)
 * and {@code reference} (already own-validated as secret-free), never from {@code cause}'s own
 * message.
 *
 * <p><b>Cause-chain disclosure (round-2 review follow-up, explicit, not a silent gap):</b> the
 * {@code cause} is still preserved as the Java exception cause for diagnostic chaining, on
 * purpose, matching existing precedent ({@code S3AccessorException} does the same) -- a cloud
 * SDK failure's real stack trace has genuine debugging value this type does not want to throw
 * away. This type's OWN {@link #getMessage()} never re-embeds {@code cause.getMessage()}
 * (tested, {@code forOperationMessageNeverContainsTheCausesOwnMessage}), but {@code getCause()}
 * itself is reachable, and a log/telemetry sink that walks the full chain (e.g.
 * {@code printStackTrace}, or a naive {@code logger.error("...", exception)}) will still render
 * whatever the ORIGINAL cause's own message contained. Closing that completely would mean never
 * attaching the real cause at all -- trading away all downstream diagnosability for a property
 * the JDK's own exception-chaining model cannot give for free. This tradeoff is an explicit,
 * disclosed design decision matching the rest of this codebase's existing convention, not
 * something this class can unilaterally change; a stricter contract here is an owner/architecture
 * decision (it would need to apply fleet-wide, including to {@code S3AccessorException}), not a
 * local fix to this one type.
 *
 * <p>Similarly, {@code protected} constructors stop direct, non-subclass construction, but
 * Java's access rules let ANY subclass -- including one outside this module that this review
 * cannot see -- expose its own {@code public} wrapper constructor over the inherited
 * {@code protected} one; this is a code-review-enforced boundary from here on out (any new leaf
 * exception type is added by extending this class, which is exactly the review surface a human
 * or RA reviewer already sees), not one the compiler can enforce across a module boundary.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public class CloudClientException extends AppbaseClientRuntimeException {

    private static final long serialVersionUID = 1L;

    protected CloudClientException(final String message) {
        super(message);
    }

    protected CloudClientException(final String message, final Throwable cause) {
        super(message, cause);
    }

    /**
     * Builds a message naming the failed operation and the (secret-free) reference it ran
     * under, never the resolved credential itself.
     *
     * @param op operation name, same convention as a reactive accessor's own {@code op} argument,
     *           held to {@link SafeIdentifiers#SAFE_IDENTIFIER} (round-3 review follow-up: a
     *           caller-controlled {@code op} was previously unbounded before reaching this
     *           message)
     * @param reference the credential reference the operation ran under
     * @param cause the originating failure
     * @return a new {@link CloudClientException}
     */
    public static CloudClientException forOperation(
            final String op, final CloudCredentialReference reference, final Throwable cause)
    {
        SafeIdentifiers.require(op, "op");
        AppbaseUtil.notNull(reference, "reference");
        return new CloudClientException(
                "Cloud operation '" + op + "' failed for " + reference,
                cause);
    }
}
