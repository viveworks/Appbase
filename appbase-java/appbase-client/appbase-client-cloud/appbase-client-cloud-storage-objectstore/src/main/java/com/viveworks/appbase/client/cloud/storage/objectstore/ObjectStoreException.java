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

package com.viveworks.appbase.client.cloud.storage.objectstore;

import com.viveworks.appbase.client.cloud.core.error.CloudClientException;

/**
 * Thrown by any {@link ObjectStoreAccessor} leaf. Extends {@link CloudClientException} rather
 * than inventing a parallel hierarchy, so every leaf's failure is still structurally forbidden
 * from carrying a raw {@link com.viveworks.appbase.client.cloud.core.credential.CloudCredential}
 * (see {@code appbase-client-cloud-core}'s own {@code CloudClientExceptionTest}). Same
 * sanctioned-construction contract as its parent: the free-text constructors are {@code
 * protected}, not {@code public} -- a leaf in another package can only reach this type through
 * the named static factories below, never with an arbitrary caller-supplied string.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public class ObjectStoreException extends CloudClientException {

    private static final long serialVersionUID = 1L;

    protected ObjectStoreException(final String message) {
        super(message);
    }

    protected ObjectStoreException(final String message, final Throwable cause) {
        super(message, cause);
    }

    /**
     * The accessor instance is already scoped to one {@link
     * com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference} at
     * construction (via {@link com.viveworks.appbase.client.cloud.core.client.CloudClientFactory}),
     * so individual calls -- and this message -- do not repeat it.
     *
     * @param op operation name, a call-site literal, never caller-supplied data
     * @param key the object key that was not found
     * @return a new {@link ObjectStoreException}
     */
    public static ObjectStoreException notFound(final String op, final String key) {
        return new ObjectStoreException("Object store operation '" + op + "': key not found: " + key);
    }

    /**
     * {@code op} and {@code key} only -- never the range values themselves, which are plain longs anyway.
     *
     * @param op operation name, a call-site literal, never caller-supplied data
     * @param key the object key the out-of-bounds range was requested against
     * @param objectLength the object's real length
     * @param requestedStart the out-of-bounds start offset that was requested
     * @return a new {@link ObjectStoreException}
     */
    public static ObjectStoreException rangeOutOfBounds(
            final String op, final String key, final long objectLength, final long requestedStart)
    {
        return new ObjectStoreException(
                "Object store operation '" + op + "': requested range start " + requestedStart +
                        " is beyond object length " + objectLength + " for key: " + key);
    }

    /**
     * {@code op} and {@code key} only -- never the expected/actual etag, which this type's own
     * precondition contract treats the same as any other caller-supplied value worth not
     * repeating in a message.
     *
     * @param op operation name, a call-site literal, never caller-supplied data
     * @param key the object key the conditional put was rejected for
     * @return a new {@link ObjectStoreException}
     */
    public static ObjectStoreException preconditionFailed(final String op, final String key) {
        return new ObjectStoreException(
                "Object store operation '" + op + "': put precondition not satisfied for key: " + key);
    }

    /**
     * A multipart handle or receipt set is unknown, stale, or inconsistent. The opaque upload
     * identifier and provider completion coordinates are deliberately absent from the failure text.
     *
     * @param op operation name
     * @return a new {@link ObjectStoreException}
     */
    public static ObjectStoreException multipartRejected(final String op) {
        return new ObjectStoreException("Object store operation '" + op + "': multipart upload rejected");
    }

    /**
     * A finite multipart session, part, or retained-byte bound was reached. Bound values and
     * opaque provider coordinates stay out of the failure text.
     *
     * @param op operation name
     * @return a new {@link ObjectStoreException}
     */
    public static ObjectStoreException multipartLimitExceeded(final String op) {
        return new ObjectStoreException("Object store operation '" + op + "': multipart resource limit exceeded");
    }

    /**
     * Bounded provider cleanup could not prove that a multipart upload is absent. Provider
     * coordinates and messages are deliberately excluded from the subscriber-visible message.
     *
     * @param op operation name
     * @param cause originating cleanup failure
     * @return a sanitized cleanup failure
     */
    public static ObjectStoreException multipartCleanupFailed(final String op, final Throwable cause) {
        return new ObjectStoreException(
                "Object store operation '" + op + "': multipart cleanup could not be confirmed",
                cause);
    }

    /**
     * A provider operation failed. The provider's message is deliberately not copied into this
     * exception's own message; the cause remains attached under the documented cloud-exception
     * cause-chain policy.
     *
     * @param op operation name
     * @param key object key
     * @param cause originating provider failure
     * @return a sanitized {@link ObjectStoreException}
     */
    public static ObjectStoreException operationFailed(
            final String op, final String key, final Throwable cause)
    {
        return new ObjectStoreException(
                "Object store operation '" + op + "' failed for key: " + key,
                cause);
    }
}
