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

package com.viveworks.appbase.solutions.datapipeline;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable connector registry enabling configuration-only source replacement.
 * @author Navaneeth Mysore G
 */
public final class SourceConnectorRegistry {
    private final Map<String, SourceConnector> connectors;

    public SourceConnectorRegistry(final List<? extends SourceConnector> connectors) {
        Objects.requireNonNull(connectors, "connectors");
        final Map<String, SourceConnector> indexed = new LinkedHashMap<>();
        connectors.forEach(connector -> {
            final SourceConnector nonNull = Objects.requireNonNull(connector, "connector");
            if (indexed.putIfAbsent(nonNull.id(), nonNull) != null) {
                throw new IllegalArgumentException("duplicate source connector: " + nonNull.id());
            }
        });
        this.connectors = Map.copyOf(indexed);
    }

    /** Selects the configured connector without caller-code changes.
     * @param sourceId configured source identity
     * @return selected connector
     */
    public SourceConnector select(final String sourceId) {
        final String id = PipelineDefinition.requireText(sourceId, "sourceId");
        final SourceConnector selected = connectors.get(id);
        if (selected == null) {
            throw new IllegalArgumentException("unknown source connector: " + id);
        }
        return selected;
    }
}
