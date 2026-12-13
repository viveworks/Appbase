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
 * Provider-neutral, low-cardinality observability for {@code appbase-ai}: a {@code TelemetrySink}
 * SPI, the redacted-event and call-signal shapes it records, and {@code ObservableChatModel}, the
 * governed decorator that emits them on every {@code complete}/{@code stream} path, including
 * cancellation and error.
 *
 * @author Navaneeth Mysore G
 * @since 1.0.0
 */
package com.viveworks.appbase.ai.telemetry;
