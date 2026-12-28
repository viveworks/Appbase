/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/navaneeth-mysore/Appbase).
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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InvocationKindTest {

    @Test
    void supportedFor_aws_isDirect() {
        assertEquals(InvocationKind.DIRECT, InvocationKind.supportedFor(CloudProvider.AWS));
    }

    @Test
    void supportedFor_gcp_isHttpTriggered() {
        assertEquals(InvocationKind.HTTP_TRIGGERED, InvocationKind.supportedFor(CloudProvider.GCP));
    }

    @Test
    void supportedFor_azure_isHttpTriggered() {
        assertEquals(InvocationKind.HTTP_TRIGGERED, InvocationKind.supportedFor(CloudProvider.AZURE));
    }
}
