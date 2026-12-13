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

/**
 * Durable provider-neutral subject registry contract.
 * Writes must not proceed until {@link #registerWrite} returns successfully.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface SubjectRegistryService {
    ErasureGeneration allocateGeneration(CanonicalSubjectRef subject, long expectedCurrentGeneration);

    SubjectLocationRegistration registerWrite(SubjectLocationRegistration registration);

    AliasHistoryEntry recordAliasChange(AliasHistoryEntry entry);

    SubjectRegistrySnapshot snapshot(ErasureGeneration generation);

    /**
     * Rejects a restore that would reintroduce state from a stale or foreign generation.
     *
     * @param restoredGeneration generation recorded by the restored data
     * @param currentGeneration registry generation currently fencing the subject
     * @throws GenerationFenceViolationException when the restore is stale or foreign
     */
    default void validateRestore(
            final ErasureGeneration restoredGeneration,
            final ErasureGeneration currentGeneration)
    {
        if (!restoredGeneration.subject().equals(currentGeneration.subject()) ||
                restoredGeneration.value() < currentGeneration.value())
        {
            throw new GenerationFenceViolationException();
        }
    }
}
