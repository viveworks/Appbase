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

package com.viveworks.appbase.client.cloud.core.identity;

/**
 * The one documented order every {@code appbase-client-cloud-*} leaf resolves WHICH
 * {@link com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference} applies
 * to a given call, highest precedence first. {@link CloudCredentialReferenceResolver} enforces
 * this order mechanically so no leaf invents its own.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum CloudIdentityPrecedence {
    /** An explicit reference passed for this one call -- always wins. */
    EXPLICIT_OVERRIDE,
    /** A reference configured for this concern (e.g. this object-store SPI instance). */
    CONCERN_CONFIGURATION,
    /** A reference configured as this tenant's default across every concern. */
    TENANT_DEFAULT,
    /** A reference configured as this deployment's provider-wide default. */
    PROVIDER_DEFAULT
}
