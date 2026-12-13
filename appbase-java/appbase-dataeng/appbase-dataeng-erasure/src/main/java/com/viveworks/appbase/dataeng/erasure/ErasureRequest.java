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

package com.viveworks.appbase.dataeng.erasure;

import com.viveworks.appbase.dataeng.subjectregistry.CanonicalSubjectRef;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable, already-resolved erasure request accepted by {@link ErasureService}.
 *
 * @author Navaneeth Mysore G
 * @param tenantId authenticated tenant authority
 * @param subject canonical subject within the tenant
 * @param requestingPrincipal authenticated requesting principal
 * @param requesterVerification sanitized verification evidence
 * @param legalBasis asserted legal authority
 * @param scope logical erasure scope
 * @param requestFingerprint idempotency identity and canonical request digest
 * @param requestedAt request acceptance time
 * @param correlationId trace correlation identifier
 * @since 2.0.0
 */
public record ErasureRequest(
        String tenantId,
        CanonicalSubjectRef subject,
        String requestingPrincipal,
        RequesterVerification requesterVerification,
        ErasureLegalBasis legalBasis,
        ErasureScope scope,
        ErasureRequestFingerprint requestFingerprint,
        Instant requestedAt,
        String correlationId)
{
    public ErasureRequest {
        tenantId = requireText(tenantId, "tenantId");
        Objects.requireNonNull(subject, "subject");
        if (!tenantId.equals(subject.tenantId())) {
            throw new IllegalArgumentException("subject tenant must match request tenant");
        }
        requestingPrincipal = requireText(requestingPrincipal, "requestingPrincipal");
        Objects.requireNonNull(requesterVerification, "requesterVerification");
        Objects.requireNonNull(legalBasis, "legalBasis");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(requestFingerprint, "requestFingerprint");
        Objects.requireNonNull(requestedAt, "requestedAt");
        correlationId = requireText(correlationId, "correlationId");
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
