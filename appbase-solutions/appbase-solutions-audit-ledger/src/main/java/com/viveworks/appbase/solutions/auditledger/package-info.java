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

/**
 * Immutable, append-only business/transactional ledger: {@code Mono<EntryReceipt> append(LedgerEntry)}
 * assigns a durable per-ledger sequence, chains each canonical entry to its predecessor hash, persists
 * it through an attested WORM storage profile, and proves integrity on demand via streamed verification
 * rather than asserting it without evidence.
 *
 * <p>Scope: business-record append, integrity proof, retention/legal-hold policy, query/export, and
 * verification for a {@code (tenant, ledger)} chain. Out of scope: security/activity audit events,
 * build/deployment evidence, a mutable system of record, a blockchain/consensus network, or
 * application-specific accounting semantics -- hash chaining proves detected content/order changes,
 * WORM storage and signed checkpoints protect against wholesale rewrite, and confidentiality/
 * authorization/retention/key-management stay explicit controls rather than implied by "immutable".
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
package com.viveworks.appbase.solutions.auditledger;
