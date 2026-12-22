/*
* Copyright 2019 The original author or authors of Appbase
*
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package com.viveworks.appbase.ai.anthropic;

import com.anthropic.core.http.StreamResponse;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.RawMessageStreamEvent;

/**
 * Injectable native synchronous Anthropic transport seam.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface AnthropicBlockingTransport {

    Message complete(MessageCreateParams params);

    StreamResponse<RawMessageStreamEvent> stream(MessageCreateParams params);
}
