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

import java.util.Set;

/**
 * Immutable capabilities for one provider/model pairing. Mirrors {@link ChatModelCapabilities}.
 *
 * @author Navaneeth Mysore G
 * @param provider provider identifier
 * @param model model identifier
 * @param capabilities supported neutral capabilities
 * @since 2.0.0
 */
public record EmbeddingModelCapabilities(String provider, String model,
                                         Set<EmbeddingCapability> capabilities)
{

    /** Validates and defensively copies this capability set. */
    public EmbeddingModelCapabilities {
        provider = ChatLimits.requireIdentifier(provider, "provider");
        model = ChatLimits.requireIdentifier(model, "model");
        if (capabilities == null || capabilities.isEmpty() ||
                capabilities.stream().anyMatch(capability -> capability == null))
        {
            throw new EmbeddingValidationException("capabilities must not be null or empty");
        }
        capabilities = Set.copyOf(capabilities);
    }

    /**
     * Tests a capability.
     *
     * @param capability capability to test
     * @return true when supported
     */
    public boolean supports(final EmbeddingCapability capability) {
        return capabilities.contains(capability);
    }
}
