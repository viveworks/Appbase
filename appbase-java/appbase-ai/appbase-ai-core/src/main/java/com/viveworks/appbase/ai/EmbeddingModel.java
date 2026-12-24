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

import reactor.core.publisher.Mono;

/**
 * Provider-neutral, non-blocking embedding contract -- mirrors {@link ChatModel}'s shape for the
 * other half of a leaf's capability surface (Plan: "chat, stream, and embedding capability
 * mapping"). A leaf bound to a model that does not actually expose embedding still implements
 * this interface but reports that explicitly: {@link #embed} completes with an
 * {@link EmbeddingProviderException} carrying {@link EmbeddingErrorCode#UNSUPPORTED_CAPABILITY}
 * rather than attempting a doomed provider call or silently omitting the leaf.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface EmbeddingModel {

    /**
     * Describes the bound provider/model surface.
     *
     * @return immutable capabilities
     */
    EmbeddingModelCapabilities capabilities();

    /**
     * Produces one terminal response embedding every input in order.
     *
     * @param request validated provider-neutral request
     * @return lazy terminal response publisher
     */
    Mono<EmbeddingResponse> embed(EmbeddingRequest request);
}
