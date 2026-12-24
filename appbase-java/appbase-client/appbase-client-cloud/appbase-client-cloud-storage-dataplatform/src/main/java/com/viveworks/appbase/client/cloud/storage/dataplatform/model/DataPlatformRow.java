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

/**
 * One immutable, ordered result row.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @param schema row schema
 * @param values ordered row values
 * @since 2.0.0
 */
public record DataPlatformRow(DataPlatformSchema schema, List<DataPlatformValue> values) {
    public DataPlatformRow {
        if (schema == null || values == null || values.stream().anyMatch(value -> value == null) ||
                schema.columns().size() != values.size())
        {
            throw new IllegalArgumentException("row values must match the schema exactly");
        }
        values = List.copyOf(values);
    }
}
