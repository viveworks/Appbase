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
import java.util.Objects;

/**
 * Deadline-bound receipt for one downstream processor.
 *
 * @author Navaneeth Mysore G
 * @param generation erasure generation
 * @param processorRef sanitized processor reference
 * @param status processor lifecycle status
 * @param deadline acknowledgement deadline
 * @param terminalAt terminal observation time, when terminal
 * @param evidence terminal processor evidence, when available
 * @param sanitizedReason non-sensitive exception or failure reason
 * @since 2.0.0
 */
public record ProcessorReceipt(
        ErasureGeneration generation,
        String processorRef,
        ProcessorReceiptStatus status,
        Instant deadline,
        Instant terminalAt,
        ErasureEvidenceReference evidence,
        String sanitizedReason)
{
    public ProcessorReceipt {
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(processorRef, "processorRef");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(deadline, "deadline");
        if (processorRef.isBlank()) {
            throw new IllegalArgumentException("processorRef must not be blank");
        }
        if (status == ProcessorReceiptStatus.ACKNOWLEDGED &&
                (terminalAt == null || evidence == null || !evidence.authenticated()))
        {
            throw new IllegalArgumentException("acknowledgement requires authenticated evidence");
        }
        if (status == ProcessorReceiptStatus.PENDING && terminalAt != null) {
            throw new IllegalArgumentException("pending processor receipt cannot be terminal");
        }
    }
}
