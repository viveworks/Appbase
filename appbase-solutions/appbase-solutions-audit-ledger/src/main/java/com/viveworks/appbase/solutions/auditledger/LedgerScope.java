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

package com.viveworks.appbase.solutions.auditledger;

import javax.annotation.Nonnull;
import java.util.Objects;

/**
 * The {@code (tenantId, ledgerId)} pair every chain, sequence, receipt, checkpoint, and policy
 * decision is bound to. Two entries are only ever comparable, sequenced, or chained against each
 * other when their {@link LedgerScope} is {@link #equals(Object) equal} -- there is no cross-scope
 * ordering, and nothing here coerces or normalizes one scope into another.
 *
 * <p>A scope is deliberately opaque identifier material, not a trust boundary by itself: callers
 * must still derive {@code tenantId}/{@code ledgerId} from authenticated request context rather than
 * from a caller-supplied payload field (Spec AC9), so this type places no claim on <em>how</em> a
 * scope was authorized -- only on what makes two scopes the same chain.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class LedgerScope {
    /**
     * Conservative bound on {@code tenantId}/{@code ledgerId} length. Both identifiers are hashed
     * into the canonical envelope and carried on every receipt/checkpoint/export; this exists so a
     * single oversized identifier cannot inflate every downstream record (Spec AC3's "oversized
     * input" rejection applies at the scope boundary, not only to the payload).
     */
    public static final int MAX_IDENTIFIER_LENGTH = 256;

    private final String tenantId;
    private final String ledgerId;

    private LedgerScope(final String tenantId, final String ledgerId) {
        this.tenantId = tenantId;
        this.ledgerId = ledgerId;
    }

    /**
     * @param tenantId non-blank, at most {@link #MAX_IDENTIFIER_LENGTH} characters
     * @param ledgerId non-blank, at most {@link #MAX_IDENTIFIER_LENGTH} characters
     * @throws NullPointerException     if either argument is {@code null}
     * @throws IllegalArgumentException if either argument is blank or exceeds
     *                                   {@link #MAX_IDENTIFIER_LENGTH} characters
     */
    @Nonnull
    public static LedgerScope of(final String tenantId, final String ledgerId) {
        return new LedgerScope(requireValidIdentifier(tenantId, "tenantId"), requireValidIdentifier(ledgerId, "ledgerId"));
    }

    private static String requireValidIdentifier(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        if (value.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException(
                    fieldName + " must be at most " + MAX_IDENTIFIER_LENGTH + " characters, was " + value.length());
        }
        return value;
    }

    @Nonnull
    public String tenantId() {
        return tenantId;
    }

    @Nonnull
    public String ledgerId() {
        return ledgerId;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LedgerScope that)) {
            return false;
        }
        return tenantId.equals(that.tenantId) && ledgerId.equals(that.ledgerId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tenantId, ledgerId);
    }

    @Override
    public String toString() {
        return "LedgerScope[tenantId=" + tenantId + ", ledgerId=" + ledgerId + "]";
    }
}
