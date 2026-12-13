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

package com.viveworks.appbase.dataeng.subjectregistry;

import java.util.List;
import java.util.Objects;

/**
 * Complete synchronous registration for one subject-identifiable location.
 *
 * @author Navaneeth Mysore G
 * @param generation generation fencing the write
 * @param locationRef opaque location identity
 * @param locationClass storage or propagation class
 * @param mechanism declared erasure mechanism
 * @param keyMaterialRef sanitized key-material reference, when applicable
 * @param transform producing transform metadata, when applicable
 * @param processorRef sanitized downstream processor reference, when applicable
 * @param backupBounds verified replica, snapshot, and backup expiry bounds
 * @param verificationState control-verification state
 * @since 2.0.0
 */
public record SubjectLocationRegistration(
        ErasureGeneration generation,
        String locationRef,
        LocationClass locationClass,
        ErasureMechanism mechanism,
        String keyMaterialRef,
        TransformReference transform,
        String processorRef,
        List<BackupBound> backupBounds,
        ControlVerificationState verificationState)
{
    public SubjectLocationRegistration {
        Objects.requireNonNull(generation, "generation");
        locationRef = requireText(locationRef, "locationRef");
        Objects.requireNonNull(locationClass, "locationClass");
        Objects.requireNonNull(mechanism, "mechanism");
        backupBounds = List.copyOf(Objects.requireNonNull(backupBounds, "backupBounds"));
        Objects.requireNonNull(verificationState, "verificationState");
        if (isCryptoShred(mechanism)) {
            keyMaterialRef = requireText(keyMaterialRef, "keyMaterialRef");
        }
        if (mechanism == ErasureMechanism.REMATERIALIZE && transform == null) {
            throw new IllegalArgumentException("re-materialization requires transform metadata");
        }
        if (mechanism == ErasureMechanism.DOWNSTREAM_PROCESSOR_NOTICE) {
            processorRef = requireText(processorRef, "processorRef");
        }
    }

    private static boolean isCryptoShred(final ErasureMechanism mechanism) {
        return mechanism == ErasureMechanism.CRYPTO_SHRED_WRAPPED_DEK ||
                mechanism == ErasureMechanism.CRYPTO_SHRED_DEDICATED_KEY;
    }

    private static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
