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
 * Lease and monotonically increasing fence for one worker claim or takeover.
 *
 * @author Navaneeth Mysore G
 * @param generation claimed erasure generation
 * @param claimant opaque worker identity
 * @param fencingToken positive monotonic takeover token
 * @param leaseUntil claim expiry time
 * @since 2.0.0
 */
public record ErasureClaim(
        ErasureGeneration generation,
        String claimant,
        long fencingToken,
        Instant leaseUntil)
{
    public ErasureClaim {
        Objects.requireNonNull(generation, "generation");
        Objects.requireNonNull(claimant, "claimant");
        Objects.requireNonNull(leaseUntil, "leaseUntil");
        if (claimant.isBlank() || fencingToken < 1) {
            throw new IllegalArgumentException("claimant and positive fencingToken are required");
        }
    }

    /**
     * Returns whether this claim can fence and replace an expired predecessor.
     *
     * @param previous preceding claim
     * @param now current registry time
     * @return true only for the same generation, an expired lease, and a higher token
     */
    public boolean canTakeOver(final ErasureClaim previous, final Instant now) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(now, "now");
        return generation.equals(previous.generation) && !now.isBefore(previous.leaseUntil) &&
                fencingToken > previous.fencingToken;
    }
}
