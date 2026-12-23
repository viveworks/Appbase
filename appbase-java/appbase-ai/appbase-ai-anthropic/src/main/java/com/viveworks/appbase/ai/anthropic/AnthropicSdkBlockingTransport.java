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

package com.viveworks.appbase.ai.anthropic;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.RawMessageStreamEvent;

import java.util.Objects;

/**
 * Official-SDK native synchronous Anthropic transport.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class AnthropicSdkBlockingTransport implements AnthropicBlockingTransport {

    private final AnthropicClient client;

    public AnthropicSdkBlockingTransport(final AnthropicClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    @Override
    public Message complete(final MessageCreateParams params) {
        return client.messages().create(params);
    }

    @Override
    public StreamResponse<RawMessageStreamEvent> stream(final MessageCreateParams params) {
        return client.messages().createStreaming(params);
    }
}
