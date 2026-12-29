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

package com.viveworks.appbase.client.cloud.gcp.storage.objectstore;

import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreLeafConformanceTest;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Managed integration/staging binding for the identical provider-leaf conformance contract.
 */
@EnabledIfEnvironmentVariable(named = "APPBASE_GCS_PROJECT_ID", matches = ".+")
@EnabledIfEnvironmentVariable(named = "APPBASE_GCS_TEST_BUCKET", matches = ".+")
class GcsObjectStoreAccessorIT extends ObjectStoreLeafConformanceTest {

    @Override
    protected ObjectStoreAccessor accessor() {
        return GcsObjectStoreAccessor.fromDefaultCredentials(new GcsObjectStoreConfiguration(
                System.getenv("APPBASE_GCS_PROJECT_ID"),
                System.getenv("APPBASE_GCS_TEST_BUCKET")));
    }
}
