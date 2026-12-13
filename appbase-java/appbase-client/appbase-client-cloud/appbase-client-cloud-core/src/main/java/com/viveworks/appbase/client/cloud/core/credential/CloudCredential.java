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

package com.viveworks.appbase.client.cloud.core.credential;

import com.viveworks.appbase.core.util.AppbaseUtil;

/**
 * The real, resolved credential material a {@link CloudCredentialResolver} produces from a
 * {@link CloudCredentialReference} -- e.g. a provider SDK's own credentials-provider object.
 * Deliberately NOT {@code Comparable}, not a client key, and not accepted by
 * {@link com.viveworks.appbase.client.cloud.core.client.CloudClientFactory} or
 * {@link com.viveworks.appbase.client.cloud.core.error.CloudClientException} anywhere in their
 * public signatures (verified by {@code CloudClientFactoryNeverAcceptsRawCredentialTest} /
 * {@code CloudClientExceptionNeverAcceptsRawCredentialTest}) -- so a real secret, once resolved,
 * has exactly one place it can flow: into whatever provider-SDK client construction call the
 * leaf makes with {@link #getValue()}, never back out through logging, telemetry, or an
 * exception message.
 *
 * <p>{@link #toString()} never prints {@link #getValue()}, matching the existing
 * {@code fieldName='********'} redaction convention
 * ({@code com.viveworks.appbase.core.service.tracer.configuration.reporter.RemoteReporterConfiguration}
 * et al.) -- here applied to the whole wrapped value rather than one field, since the wrapped
 * value IS the secret.
 *
 * @author Navaneeth Mysore G
 * @param <C> the provider-specific credential type (e.g. an AWS SDK {@code AwsCredentialsProvider})
 * @since 2.0.0
 */
public final class CloudCredential<C> {

    private final CloudCredentialReference reference;
    private final C value;

    public CloudCredential(final CloudCredentialReference reference, final C value) {
        this.reference = AppbaseUtil.notNull(reference, "reference");
        this.value = AppbaseUtil.notNull(value, "value");
    }

    public CloudCredentialReference getReference() {
        return reference;
    }

    /**
     * The real credential material. Callers must never pass this to a logger, exception, or metric/trace tag.
     *
     * @return the wrapped credential value
     */
    public C getValue() {
        return value;
    }

    @Override
    public String toString() {
        return "CloudCredential{" +
                "reference=" + reference +
                ", value='" + AppbaseUtil.OBFUSCATE + '\'' +
                '}';
    }
}
