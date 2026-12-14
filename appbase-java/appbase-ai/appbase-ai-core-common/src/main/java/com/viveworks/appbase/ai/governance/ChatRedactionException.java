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

package com.viveworks.appbase.ai.governance;

import java.io.Serial;

/**
 * Safe terminal failure used when redaction fails or an unsafe provider failure is observed.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class ChatRedactionException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Creates a failure with a constant, non-sensitive message and no retained cause. */
    public ChatRedactionException() {
        super("chat content could not be released safely");
    }

    /** Prevents unsafe failure details from being appended after construction. */
    @Override
    public synchronized Throwable initCause(final Throwable cause) {
        throw new IllegalStateException("a redaction failure cannot retain a cause");
    }
}
