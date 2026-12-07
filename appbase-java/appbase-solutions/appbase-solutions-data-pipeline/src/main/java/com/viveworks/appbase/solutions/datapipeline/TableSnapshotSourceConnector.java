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

import java.util.Objects;

/** Table-snapshot source leaf backed by a replaceable provider adapter.
 * @author Navaneeth Mysore G
 */
public final class TableSnapshotSourceConnector implements SourceConnector {
    private final String id;
    private final SourceBatchReader reader;

    public TableSnapshotSourceConnector(final String id, final SourceBatchReader reader) {
        this.id = PipelineDefinition.requireText(id, "id");
        this.reader = Objects.requireNonNull(reader, "reader");
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public SourceBatch read(final SourceReadRequest request) {
        return Objects.requireNonNull(reader.read(Objects.requireNonNull(request, "request")), "batch");
    }
}
