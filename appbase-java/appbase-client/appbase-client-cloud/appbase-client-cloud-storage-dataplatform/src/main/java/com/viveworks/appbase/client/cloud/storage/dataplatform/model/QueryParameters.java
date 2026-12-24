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

package com.viveworks.appbase.client.cloud.storage.dataplatform.model;

import java.util.List;
import java.util.Map;

/**
 * Exactly one structured binding grammar; values are never interpolated into SQL.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class QueryParameters {
    /**
     * Binding grammar selected for a request.
     *
     * @author Navaneeth Mysore G
     * @since 2.0.0
     */
    public enum Style { NONE, NAMED, POSITIONAL }

    private final Style style;
    private final Map<String, DataPlatformValue> named;
    private final List<DataPlatformValue> positional;

    private QueryParameters(
            final Style style,
            final Map<String, DataPlatformValue> named,
            final List<DataPlatformValue> positional)
    {
        this.style = style;
        this.named = Map.copyOf(named);
        this.positional = List.copyOf(positional);
    }

    public static QueryParameters none() {
        return new QueryParameters(Style.NONE, Map.of(), List.of());
    }

    /**
     * Creates named structured bindings.
     *
     * @param values named typed values
     * @return validated named bindings
     */
    public static QueryParameters named(final Map<String, DataPlatformValue> values) {
        if (values == null || values.isEmpty() || values.keySet().stream().anyMatch(QueryParameters::invalidName) ||
                values.values().stream().anyMatch(value -> value == null))
        {
            throw new IllegalArgumentException("named parameters require non-blank names and non-null typed values");
        }
        return new QueryParameters(Style.NAMED, values, List.of());
    }

    /**
     * Creates positional structured bindings.
     *
     * @param values ordered typed values
     * @return validated positional bindings
     */
    public static QueryParameters positional(final List<DataPlatformValue> values) {
        if (values == null || values.isEmpty() || values.stream().anyMatch(value -> value == null)) {
            throw new IllegalArgumentException("positional parameters require non-null typed values");
        }
        return new QueryParameters(Style.POSITIONAL, Map.of(), values);
    }

    private static boolean invalidName(final String name) {
        return name == null || !name.matches("[A-Za-z][A-Za-z0-9_]{0,127}");
    }

    public Style getStyle() { return style; }
    public Map<String, DataPlatformValue> getNamed() { return named; }
    public List<DataPlatformValue> getPositional() { return positional; }
}
