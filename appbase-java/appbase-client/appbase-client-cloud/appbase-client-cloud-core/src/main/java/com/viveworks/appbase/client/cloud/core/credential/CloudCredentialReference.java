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

import com.viveworks.appbase.client.core.clientkey.comparablevalue.ComparableValue;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.core.util.AppbaseUtil;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An opaque, tenant-scoped pointer to cloud credential material -- never the material itself.
 * {@code referenceId} names WHERE a {@link CloudCredentialResolver} should look (a secrets-
 * manager path, a profile name, a service-account key id, ...); it is never the raw secret
 * value. This is a structural guarantee, not a runtime check: the type has exactly three
 * {@code String}/{@link CloudProvider} fields and no field shaped to hold a credential value,
 * so there is nothing here for {@link #toString()}, logging, or metrics/tracing tags to leak --
 * unlike {@link CloudCredential}, which does wrap real material and is deliberately a
 * completely separate, non-{@link Comparable}, non-key type so the two are never confused.
 *
 * <p>{@code tenantId} and {@code referenceId} must match {@link #SAFE_IDENTIFIER} -- bounded
 * length (128 chars), a narrow charset (alphanumeric, {@code .}, {@code _}, {@code -}),
 * starting with a letter or digit. This is a secret-safe/low-cardinality IDENTIFIER contract,
 * not a secret-detection one: it cannot prove a value is never a credential (no pattern check
 * can), but it does reject the shapes a real secret value overwhelmingly has in practice --
 * base64/hex blobs carrying {@code +}, {@code /}, {@code =}, whitespace, or run well past 128
 * characters -- while still accepting every reference id a configuration path, profile name, or
 * key id actually needs. The charset excludes {@code ':'} and {@code '|'} by construction, which
 * is also exactly what lets {@link com.viveworks.appbase.client.cloud.core.naming.CloudClientNames}
 * build a delimiter-joined label from this reference's fields without two different
 * (provider, tenantId, referenceId) triples ever producing the same label string.
 *
 * <p>Implements {@link ComparableValue} (not {@code PoolableComparableValue}) deliberately: one
 * reference exists per (provider, tenant, concern) -- a small, low-churn, naturally-immutable
 * set -- not a connection-pool key cycling at request rate, so it does not need
 * {@code Poolable}'s mutable init/clean recycling contract the way
 * {@link com.viveworks.appbase.client.core.clientkey.clusterid.ClusterIdValue} does. A leaf's
 * own {@code AppbaseClientKey<CloudCredentialReference>} composes this directly.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class CloudCredentialReference implements ComparableValue {

    /**
     * Bounded, narrow-charset identifier shape required of {@code tenantId}/{@code referenceId}:
     * starts with a letter or digit, then up to 127 more of letter/digit/{@code .}/{@code _}/
     * {@code -}, 128 characters total at most.
     */
    static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");

    private final CloudProvider provider;
    private final String tenantId;
    private final String referenceId;

    public CloudCredentialReference(final CloudProvider provider, final String tenantId, final String referenceId) {
        this.provider = AppbaseUtil.notNull(provider, "provider");
        this.tenantId = requireSafeIdentifier(AppbaseUtil.notBlank(tenantId, "tenantId").toString(), "tenantId");
        this.referenceId = requireSafeIdentifier(AppbaseUtil.notBlank(referenceId, "referenceId").toString(), "referenceId");
    }

    private static String requireSafeIdentifier(final String value, final String argumentName) {
        if (!SAFE_IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    argumentName + " must match " + SAFE_IDENTIFIER.pattern() + " (bounded, narrow-charset identifier, "
                            + "not a secret value): rejected the supplied value");
        }
        return value;
    }

    public CloudProvider getProvider() {
        return provider;
    }

    public String getTenantId() {
        return tenantId;
    }

    public String getReferenceId() {
        return referenceId;
    }

    @Override
    public int compareTo(@NotNull final Object other) {
        AppbaseUtil.notNull(other, "other");
        if (!(other instanceof CloudCredentialReference)) {
            throw new IllegalArgumentException("other must be of type " + CloudCredentialReference.class.getName());
        }
        final CloudCredentialReference that = (CloudCredentialReference) other;
        int cmp = this.provider.compareTo(that.provider);
        if (cmp != 0) {
            return cmp;
        }
        cmp = this.tenantId.compareTo(that.tenantId);
        if (cmp != 0) {
            return cmp;
        }
        return this.referenceId.compareTo(that.referenceId);
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CloudCredentialReference)) {
            return false;
        }
        final CloudCredentialReference that = (CloudCredentialReference) o;
        return provider == that.provider
                && tenantId.equals(that.tenantId)
                && referenceId.equals(that.referenceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(provider, tenantId, referenceId);
    }

    /** Safe to print/log unmasked: none of the three fields is, or ever holds, a credential value. */
    @Override
    public String toString() {
        return "CloudCredentialReference{" +
                "provider=" + provider +
                ", tenantId='" + tenantId + '\'' +
                ", referenceId='" + referenceId + '\'' +
                '}';
    }
}
