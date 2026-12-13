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
 * message. The {@code cause} itself is still preserved as the Java exception cause for
 * diagnostic chaining (matching existing precedent, e.g. {@code S3AccessorException}) -- this
 * type does not re-embed {@code cause.getMessage()} into its own message, but a log sink that
 * renders a full cause chain is its own, separate redaction concern this type cannot reach into.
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
     * @param op operation name, same convention as a reactive accessor's own {@code op} argument
     * @param reference the credential reference the operation ran under
     * @param cause the originating failure
     * @return a new {@link CloudClientException}
     */
    public static CloudClientException forOperation(final String op, final CloudCredentialReference reference, final Throwable cause) {
        AppbaseUtil.notBlank(op, "op");
        AppbaseUtil.notNull(reference, "reference");
        return new CloudClientException(
                "Cloud operation '" + op + "' failed for " + reference,
                cause);
    }
}
