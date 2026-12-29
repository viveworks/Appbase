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

package com.viveworks.appbase.client.cloud.secrets;

import com.viveworks.appbase.client.cloud.core.SafeIdentifiers;

import java.util.Objects;

/**
 * A versioned reference only. No secret value, credential, or provider URI crosses this API.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class SecretReference {

    private final SecretLocator locator;
    private final String versionId;

    public SecretReference(final SecretLocator locator, final String versionId) {
        this.locator = Objects.requireNonNull(locator, "locator");
        this.versionId = SafeIdentifiers.require(versionId, "versionId");
    }

    public SecretLocator getLocator() {
        return locator;
    }

    public String getVersionId() {
        return versionId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SecretReference)) {
            return false;
        }
        final SecretReference that = (SecretReference) other;
        return locator.equals(that.locator) && versionId.equals(that.versionId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(locator, versionId);
    }

    @Override
    public String toString() {
        return "SecretReference[redacted]";
    }
}
