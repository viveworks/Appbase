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

import com.openai.core.http.StreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;

/**
 * Injectable native synchronous OpenAI transport seam.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface OpenAiBlockingTransport {

    ChatCompletion complete(ChatCompletionCreateParams params);

    StreamResponse<ChatCompletionChunk> stream(ChatCompletionCreateParams params);
}
