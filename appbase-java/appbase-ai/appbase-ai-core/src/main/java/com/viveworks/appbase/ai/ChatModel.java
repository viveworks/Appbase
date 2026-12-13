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

package com.viveworks.appbase.ai;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A provider-neutral, reactive chat completion SPI.
 *
 * <p>This is the raw, ungoverned seam a provider leaf (e.g. {@code appbase-ai-openai}) implements.
 * It carries no budget authorization, redaction, or telemetry of its own; a later epic task composes
 * those as a decorator around any {@code ChatModel} implementation, applied identically to both
 * {@link #complete(ChatRequest)} and {@link #stream(ChatRequest)}, including their cancellation and
 * error paths. A leaf reports its own failures as a {@link ChatProviderException} signalled through
 * the returned publisher; it never throws a provider SDK exception type across this boundary.
 *
 * <p>Every method here is non-blocking: implementations must not block the calling thread while
 * waiting on provider I/O. A sibling, independently-implemented synchronous SPI for callers that need
 * one is a later epic task, and is never built as a facade over this interface.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public interface ChatModel {

    /**
     * What this implementation supports.
     *
     * @return this model's capabilities
     */
    ChatModelCapabilities capabilities();

    /**
     * Completes a request in one shot.
     *
     * @param request the provider-neutral request
     * @return a {@link Mono} that emits exactly one {@link ChatResponse}, or errors with a
     *         {@link ChatProviderException}; cancelling the subscription propagates to the provider call
     */
    Mono<ChatResponse> complete(final ChatRequest request);

    /**
     * Completes a request as an incremental stream.
     *
     * @param request the provider-neutral request
     * @return a {@link Flux} that emits zero or more non-terminal {@link ChatChunk}s followed by exactly
     *         one terminal chunk, or errors with a {@link ChatProviderException}; cancelling the
     *         subscription propagates to the provider call, and a slow subscriber's backpressure
     *         propagates upstream rather than buffering without bound
     */
    Flux<ChatChunk> stream(final ChatRequest request);
}
