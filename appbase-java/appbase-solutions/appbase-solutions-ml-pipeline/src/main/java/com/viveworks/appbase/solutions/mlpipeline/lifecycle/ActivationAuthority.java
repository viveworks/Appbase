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
package com.viveworks.appbase.solutions.mlpipeline.lifecycle;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public final class ActivationAuthority {
    private final Supplier<ActivationId> idSource;
    private final Map<ActivationId, ServingLoadTicket> tickets = new ConcurrentHashMap<>();

    public ActivationAuthority() {
        this(ActivationId::random);
    }

    ActivationAuthority(Supplier<ActivationId> idSource) {
        this.idSource = java.util.Objects.requireNonNull(idSource, "idSource");
    }

    public ServingLoadTicket issue(
            String tenant, String modelName, String modelVersion, Sha256Digest artifactDigest,
            Sha256Digest inputSchemaFingerprint, Sha256Digest outputSchemaFingerprint,
            SparkCompatibility compatibility) {
        var id = java.util.Objects.requireNonNull(idSource.get(), "activation ID source returned null");
        var ticket = new ServingLoadTicket(tenant, modelName, modelVersion, artifactDigest,
                inputSchemaFingerprint, outputSchemaFingerprint, id, compatibility);
        if (tickets.putIfAbsent(id, ticket) != null) {
            throw new IllegalStateException("activation ID was already issued by this process");
        }
        return ticket;
    }

    public void requireCurrent(ServingLoadTicket ticket) {
        if (ticket == null || !ticket.equals(tickets.get(ticket.activationId()))) {
            throw new IllegalStateException("ticket is stale, unknown, or identity-substituted");
        }
    }

    public void remove(ServingLoadTicket ticket, ServingState state) {
        requireCurrent(ticket);
        ServingTransitions.requireRemoval(state);
        if (!tickets.remove(ticket.activationId(), ticket)) {
            throw new IllegalStateException("ticket was removed concurrently");
        }
    }
}
