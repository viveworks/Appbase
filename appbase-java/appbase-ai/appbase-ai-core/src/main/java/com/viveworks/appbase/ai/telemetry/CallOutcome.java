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

package com.viveworks.appbase.ai.telemetry;

/**
 * How a {@link com.viveworks.appbase.ai.ChatModel} call concluded. A fixed, low-cardinality set by
 * construction, so it is always safe to use as a metric tag value.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public enum CallOutcome {

    /** The call completed and the delegate's response or stream reached its terminal chunk. */
    SUCCESS,

    /** The delegate, or governance ahead of it, signalled an error. */
    ERROR,

    /** The subscriber cancelled while the call was in flight. */
    CANCELLED
}
