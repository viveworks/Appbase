/*
* Copyright 2019 The original author or authors of Appbase
*
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package com.viveworks.appbase.ai.openai;

import com.openai.client.OpenAIClient;
import com.openai.core.http.StreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

import java.util.Objects;

/**
 * Official-SDK native synchronous OpenAI transport.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class OpenAiSdkBlockingTransport implements OpenAiBlockingTransport {

    private final OpenAIClient client;

    public OpenAiSdkBlockingTransport(final OpenAIClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    @Override
    public ChatCompletion complete(final ChatCompletionCreateParams params) {
        return client.chat().completions().create(params);
    }

    @Override
    public StreamResponse<ChatCompletionChunk> stream(final ChatCompletionCreateParams params) {
        return client.chat().completions().createStreaming(params);
    }
}
