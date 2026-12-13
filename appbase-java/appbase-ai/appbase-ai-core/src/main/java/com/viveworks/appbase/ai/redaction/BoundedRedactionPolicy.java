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

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A {@link RedactionPolicy} that applies an ordered list of {@link RedactionRule}s, bounded so it
 * can never be made to do unbounded work or echo unredacted content back to a caller.
 *
 * <p>Two bounds enforce this: input longer than {@link #maxInputLength()} is replaced outright by
 * {@link #OVERSIZED_MARKER} without ever being matched against a pattern (the scan itself, not just
 * its result, is the thing being bounded), and every rule's replacement is the rule's own fixed
 * token, never text derived from the match. If any rule throws while matching, the whole input is
 * replaced by {@link #RULE_FAILURE_MARKER}: a redaction policy fails closed, never open.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
public final class BoundedRedactionPolicy implements RedactionPolicy {

    /** Returned in place of input longer than {@link #maxInputLength()}. */
    public static final String OVERSIZED_MARKER = "[REDACTED:OVERSIZED]";

    /** Returned in place of input a rule failed to scan. */
    public static final String RULE_FAILURE_MARKER = "[REDACTED:UNSCANNABLE]";

    private static final List<RedactionRule> DEFAULT_RULES = List.of(
            new RedactionRule(
                    "bearer-token",
                    Pattern.compile("(?i)\\b(?:bearer|api[_-]?key|secret|password|token)\\b\\s*[:=]\\s*\\S+"),
                    "[REDACTED:SECRET]"),
            new RedactionRule(
                    "email",
                    Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+"),
                    "[REDACTED:EMAIL]"),
            new RedactionRule(
                    "ssn",
                    Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b"),
                    "[REDACTED:SSN]"),
            new RedactionRule(
                    "credit-card",
                    Pattern.compile("\\b(?:\\d[ -]?){13,16}\\b"),
                    "[REDACTED:CARD]"),
            new RedactionRule(
                    "phone",
                    Pattern.compile("\\+?\\d{1,3}?[-.\\s]?\\(?\\d{3}\\)?[-.\\s]?\\d{3}[-.\\s]?\\d{4}\\b"),
                    "[REDACTED:PHONE]"));

    private final List<RedactionRule> rules;
    private final int maxInputLength;

    /**
     * Creates a policy applying {@code rules} in order, refusing to scan input over
     * {@code maxInputLength} characters.
     *
     * @param rules          the rules to apply, in order; copied defensively
     * @param maxInputLength the longest input this policy will attempt to scan; strictly positive
     */
    public BoundedRedactionPolicy(final List<RedactionRule> rules, final int maxInputLength) {
        Objects.requireNonNull(rules, "rules must not be null");
        if (maxInputLength <= 0) {
            throw new ChatValidationException("maxInputLength", "must be strictly positive");
        }
        this.rules = List.copyOf(rules);
        this.maxInputLength = maxInputLength;
    }

    /**
     * Creates a policy applying a built-in set of common PII/secret rules (bearer-style tokens,
     * email, SSN, credit-card-like digit runs, phone numbers), refusing to scan input over
     * {@code maxInputLength} characters. The built-in rules are a best-effort baseline, not an
     * exhaustive PII classifier; callers with stricter requirements should supply their own rules.
     *
     * @param maxInputLength the longest input this policy will attempt to scan; strictly positive
     * @return the policy
     */
    public static BoundedRedactionPolicy withDefaultRules(final int maxInputLength) {
        return new BoundedRedactionPolicy(DEFAULT_RULES, maxInputLength);
    }

    /**
     * The longest input this policy will attempt to scan before failing closed to
     * {@link #OVERSIZED_MARKER}.
     *
     * @return the bound, in characters
     */
    public int maxInputLength() {
        return maxInputLength;
    }

    @Override
    public String redact(final String text) {
        if (text == null) {
            return null;
        }
        if (text.length() > maxInputLength) {
            return OVERSIZED_MARKER;
        }
        try {
            String result = text;
            for (final RedactionRule rule : rules) {
                result = rule.pattern().matcher(result).replaceAll(rule.replacementToken());
            }
            return result;
        } catch (final RuntimeException ex) {
            return RULE_FAILURE_MARKER;
        }
    }
}
