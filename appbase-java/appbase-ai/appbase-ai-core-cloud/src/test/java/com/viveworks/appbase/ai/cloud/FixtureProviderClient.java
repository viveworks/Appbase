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

package com.viveworks.appbase.ai.cloud;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A fixture "provider client" standing in for a real SDK client's own call methods. Exists so
 * this module's fixtures can inject an asynchronous or mid-stream failure (not just a
 * synchronous client-acquisition throw) and a never-completing call -- a {@code T = String}
 * fixture with no call methods at all could only ever model a synchronous acquisition failure,
 * which is exactly the gap round-1 review finding H1 named.
 *
 * @author Navaneeth Mysore G
 */
interface FixtureProviderClient {

    /**
     * @return the value a successful {@code complete} call yields; may itself be a {@link Mono}
     *         that later signals an error or never completes, simulating an asynchronous
     *         provider failure or a hang
     */
    Mono<String> complete();

    /**
     * @return the values a successful {@code stream} call yields; may itself be a {@link Flux}
     *         that later signals an error or never completes, simulating a mid-stream provider
     *         failure or a hang
     */
    Flux<String> stream();
}
