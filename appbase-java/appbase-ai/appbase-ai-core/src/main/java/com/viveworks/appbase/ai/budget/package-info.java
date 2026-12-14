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
 * Pre-I/O budget authorization and single reconciliation for the reactive {@code ChatModel} SPI.
 * {@link com.viveworks.appbase.ai.budget.BudgetingChatModel} decorates a {@code ChatModel} so
 * every call estimates and atomically reserves budget before any provider I/O, then reconciles
 * that one reservation exactly once from the delegate's real, terminal outcome -- a response's
 * reported usage, a release on a known-non-billable failure, or an ambiguous outcome otherwise.
 * {@link com.viveworks.appbase.ai.budget.InMemoryBudgetLedger} is this package's deterministic,
 * thread-safe reference {@link com.viveworks.appbase.ai.budget.BudgetLedger}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */

package com.viveworks.appbase.ai.budget;
