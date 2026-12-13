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

import com.viveworks.appbase.dataeng.subjectregistry.ErasureGeneration;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Durable receipt whose terminal effectiveness is derived from its complete manifest.
 *
 * @author Navaneeth Mysore G
 * @param generation fenced subject generation
 * @param requestFingerprint idempotency fingerprint
 * @param status durable lifecycle status
 * @param receivedAt request acceptance time
 * @param updatedAt latest state transition time
 * @param overallEffectiveAt latest terminal manifest evidence time
 * @param manifest complete snapshot-bound location manifest
 * @param sanitizedEvidenceRefs non-sensitive evidence references
 * @param cancellationRejected whether a late cancellation was rejected
 * @param sanitizedReason non-sensitive status reason
 * @since 2.0.0
 */
public record ErasureReceipt(
        ErasureGeneration generation,
        String requestFingerprint,
        ErasureStatus status,
        Instant receivedAt,
        Instant updatedAt,
        Instant overallEffectiveAt,
        List<ErasureManifestEntry> manifest,
        List<String> sanitizedEvidenceRefs,
        boolean cancellationRejected,
        String sanitizedReason)
{
    public ErasureReceipt {
        Objects.requireNonNull(generation, "generation");
        requestFingerprint = requireText(requestFingerprint, "requestFingerprint");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(receivedAt, "receivedAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        manifest = List.copyOf(Objects.requireNonNull(manifest, "manifest"));
        sanitizedEvidenceRefs = List.copyOf(
                Objects.requireNonNull(sanitizedEvidenceRefs, "sanitizedEvidenceRefs"));
        if (status == ErasureStatus.COMPLETED) {
            validateCompleted(overallEffectiveAt, manifest);
        } else if (overallEffectiveAt != null) {
            throw new IllegalArgumentException("only completed receipts have overallEffectiveAt");
        }
    }

    private static void validateCompleted(
            final Instant overallEffectiveAt,
            final List<ErasureManifestEntry> manifest)
    {
        Objects.requireNonNull(overallEffectiveAt, "overallEffectiveAt");
        if (manifest.isEmpty() || manifest.stream().anyMatch(entry ->
                entry.state() != ManifestEntryState.EFFECTIVE &&
                        entry.state() != ManifestEntryState.APPROVED_EXCEPTION))
        {
            throw new IllegalArgumentException("completed receipts require a terminal manifest");
        }
        final Instant latest = manifest.stream()
                .filter(entry -> entry.actualEffectiveAt() != null)
                .map(ErasureManifestEntry::actualEffectiveAt)
                .max(Instant::compareTo)
                .orElse(overallEffectiveAt);
        if (!overallEffectiveAt.equals(latest)) {
            throw new IllegalArgumentException("overallEffectiveAt must equal latest manifest evidence");
        }
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
