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

package com.viveworks.appbase.client.cloud.azure.storage.objectstore;

import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.storage.blob.BlobContainerClientBuilder;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreAccessor;
import com.viveworks.appbase.client.cloud.storage.objectstore.ObjectStoreLeafConformanceTest;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.URI;

/**
 * Managed integration/staging binding for the identical provider-leaf conformance contract.
 */
@EnabledIfEnvironmentVariable(named = "APPBASE_AZURE_BLOB_ENDPOINT", matches = "https://.+")
@EnabledIfEnvironmentVariable(named = "APPBASE_AZURE_BLOB_ACCOUNT", matches = ".+")
@EnabledIfEnvironmentVariable(named = "APPBASE_AZURE_BLOB_TEST_CONTAINER", matches = ".+")
class AzureBlobObjectStoreAccessorIT extends ObjectStoreLeafConformanceTest {

    @Override
    protected ObjectStoreAccessor accessor() {
        final AzureBlobObjectStoreConfiguration configuration =
                new AzureBlobObjectStoreConfiguration(
                        URI.create(System.getenv("APPBASE_AZURE_BLOB_ENDPOINT")),
                        System.getenv("APPBASE_AZURE_BLOB_ACCOUNT"),
                        System.getenv("APPBASE_AZURE_BLOB_TEST_CONTAINER"));
        return new AzureBlobObjectStoreAccessor(new BlobContainerClientBuilder()
                .endpoint(configuration.getEndpoint().toString())
                .credential(new DefaultAzureCredentialBuilder().build())
                .containerName(configuration.getContainer())
                .buildAsyncClient());
    }
}
