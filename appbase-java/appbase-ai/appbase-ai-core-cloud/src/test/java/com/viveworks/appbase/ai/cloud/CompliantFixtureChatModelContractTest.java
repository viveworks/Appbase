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

package com.viveworks.appbase.ai.cloud;

import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatModel;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.cloud.testkit.AiCloudBoundaryContractTest;
import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;

import java.util.List;
import java.util.Map;

/**
 * This module's own proof that {@link AiCloudBoundaryContractTest} passes a leaf that genuinely
 * honors the Cloud-to-AI boundary.
 *
 * @author Navaneeth Mysore G
 */
class CompliantFixtureChatModelContractTest extends AiCloudBoundaryContractTest<String> {

    @Override
    protected CloudCredentialReference reference() {
        return new CloudCredentialReference(CloudProvider.AWS, "tenant-a", "fixture-ref");
    }

    @Override
    protected ChatModel modelFor(final AiCloudClientScope<String> scope) {
        return new CompliantFixtureChatModel(scope);
    }

    @Override
    protected ChatRequest sampleRequest() {
        return new ChatRequest("req-1", "fixture-model",
                List.of(new ChatMessage(ChatRole.USER, "hello", Map.of())), Map.of());
    }
}
