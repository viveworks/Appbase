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

/** Shipped bootstrap default that preserves the row at every valid stage transition.
 * @author Navaneeth Mysore G
 */
public enum IdentityDataPipelineTransform implements DataPipelineTransform {
    INSTANCE;

    @Override
    public PipelineRow transform(final PipelineStage inputStage, final PipelineStage outputStage,
                                 final PipelineRow row)
    {
        Objects.requireNonNull(inputStage, "inputStage");
        Objects.requireNonNull(outputStage, "outputStage");
        Objects.requireNonNull(row, "row");
        if (outputStage.ordinal() != inputStage.ordinal() + 1) {
            throw new IllegalArgumentException("transform must advance exactly one pipeline stage");
        }
        return row;
    }
}
