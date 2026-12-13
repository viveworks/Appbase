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

package com.viveworks.appbase.client.cloud.core;

/**
 * The three clouds every {@code appbase-client-cloud-*} SPI (architecture doc §2.1) names a
 * leaf for. Deliberately closed (not an open string) so every shared type keyed on provider --
 * {@link com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference} chief
 * among them -- fails to compile rather than fails at runtime if a caller mistypes one.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum CloudProvider {
    AWS,
    GCP,
    AZURE
}
