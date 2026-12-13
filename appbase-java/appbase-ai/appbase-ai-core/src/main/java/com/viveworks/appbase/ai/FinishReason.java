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

/**
 * The provider-neutral reason a {@link ChatResponse} or terminal {@link ChatChunk} stopped.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public enum FinishReason {
    /** The model reached a natural stopping point. */
    STOP,
    /** The response was truncated at a length limit. */
    LENGTH,
    /** The provider's own content filter suppressed the response. */
    CONTENT_FILTER,
    /** The call ended in a provider-side error after producing partial or no content. */
    ERROR
}
