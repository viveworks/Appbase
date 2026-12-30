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

package com.viveworks.appbase.client.cloud.aws.lambda;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A Lambda version or alias qualifier for one {@link LambdaFunctionInvoker}. The merged Plan
 * restricts this to exactly two kinds -- a numeric {@link #version} or a named, mutable {@link
 * #alias} -- and never an "immutable alias": there is deliberately no third factory here, and
 * neither existing factory's own javadoc describes its result as pinned or immutable. An alias's
 * own AWS-side mutability (Lambda may repoint it to a different underlying version between any
 * two calls) is a real consequence callers must not design around: nothing here caches or
 * otherwise assumes an alias resolves to the same version twice, including across a caller's own
 * retry of a {@link com.viveworks.appbase.client.cloud.serverless.invoke.InvokeResult#notDispatched}
 * outcome.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class LambdaQualifier {

    private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9]{1,128}");
    private static final Pattern ALIAS_PATTERN = Pattern.compile("[a-zA-Z0-9_-]{1,128}");
    private static final Pattern NUMERIC_PATTERN = Pattern.compile("[0-9]+");

    /** Which of the two permitted qualifier kinds a {@link LambdaQualifier} holds. */
    public enum Kind {
        VERSION,
        ALIAS
    }

    private final Kind kind;
    private final String value;

    private LambdaQualifier(final Kind kind, final String value) {
        this.kind = kind;
        this.value = value;
    }

    /**
     * A specific, numbered Lambda version -- stable by AWS's own design: a published version's
     * code and configuration never change once published.
     *
     * @param version the version number, e.g. {@code "3"}
     * @return a new {@link LambdaQualifier} of {@link Kind#VERSION}
     * @throws IllegalArgumentException if the version is not a numbered version
     */
    public static LambdaQualifier version(final String version) {
        if (version == null || !VERSION_PATTERN.matcher(version).matches()) {
            throw new IllegalArgumentException("Lambda version must be a numbered version (1-128 digits)");
        }
        return new LambdaQualifier(Kind.VERSION, version);
    }

    /**
     * A named Lambda alias -- mutable by AWS's own design: see this class's javadoc for why
     * nothing here treats one as pinned.
     *
     * @param aliasName the alias name, e.g. {@code "PROD"}
     * @return a new {@link LambdaQualifier} of {@link Kind#ALIAS}
     * @throws IllegalArgumentException if the alias is invalid or all numeric
     */
    public static LambdaQualifier alias(final String aliasName) {
        if (aliasName == null || !ALIAS_PATTERN.matcher(aliasName).matches() ||
                NUMERIC_PATTERN.matcher(aliasName).matches())
        {
            throw new IllegalArgumentException("Lambda alias must be 1-128 AWS alias characters and not all numeric");
        }
        return new LambdaQualifier(Kind.ALIAS, aliasName);
    }

    public Kind getKind() {
        return kind;
    }

    public String getValue() {
        return value;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LambdaQualifier)) {
            return false;
        }
        final LambdaQualifier that = (LambdaQualifier) o;
        return kind == that.kind && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, value);
    }

    /** Safe to print/log unmasked: a version number or alias name, never a credential or payload value. */
    @Override
    public String toString() {
        return "LambdaQualifier{kind=" + kind + ", value='" + value + "'}";
    }
}
