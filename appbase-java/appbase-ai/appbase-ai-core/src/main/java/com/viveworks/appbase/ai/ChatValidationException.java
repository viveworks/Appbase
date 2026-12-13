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
 * A provider-neutral request (or one of its component models) failed a structural invariant before
 * any provider I/O was attempted: an invalid role, out-of-bounds content, or metadata exceeding its
 * bound. Thrown at construction by the immutable model types themselves, so a {@link ChatRequest}
 * can never exist in a state this exception would describe.
 *
 * @param field  the name of the field that failed, e.g. {@code "content"} or {@code "metadata"}
 * @param reason a short, non-sensitive description of why it failed; never echoes the rejected value
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class ChatValidationException extends ChatModelException {

    private final String field;
    private final String reason;

    public ChatValidationException(final String field, final String reason) {
        super(field + ": " + reason);
        this.field = field;
        this.reason = reason;
    }

    public String field() {
        return field;
    }

    public String reason() {
        return reason;
    }
}
