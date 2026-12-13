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

package com.viveworks.appbase.ai.redaction;

import com.viveworks.appbase.ai.ChatValidationException;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One find-and-replace rule a {@link RedactionPolicy} applies. The replacement is always a short,
 * fixed, caller-supplied token; it is never derived from the matched text, so a rule can never echo
 * any part of the sensitive content it just matched back into the "redacted" output.
 *
 * @param name              a short, stable identifier for this rule, e.g. {@code "email"}; never blank
 * @param pattern           the pattern identifying text to replace
 * @param replacementToken  the fixed token substituted for every match, e.g. {@code "[REDACTED:EMAIL]"};
 *                         never blank
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public record RedactionRule(String name, Pattern pattern, String replacementToken) {

    public RedactionRule {
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(pattern, "pattern must not be null");
        Objects.requireNonNull(replacementToken, "replacementToken must not be null");
        if (name.isBlank()) {
            throw new ChatValidationException("name", "must not be blank");
        }
        if (replacementToken.isBlank()) {
            throw new ChatValidationException("replacementToken", "must not be blank");
        }
    }
}
