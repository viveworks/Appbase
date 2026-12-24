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

package com.viveworks.appbase.client.cloud.storage.dataplatform.spi;

import com.viveworks.appbase.client.cloud.storage.dataplatform.model.CancellationReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.DataPlatformRow;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.PageRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryId;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryReceipt;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryRequest;
import com.viveworks.appbase.client.cloud.storage.dataplatform.model.QueryStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Provider-leaf seam; native SDK/JDBC types never cross it.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public interface DataPlatformDriver {
    Mono<QueryReceipt> submit(final QueryRequest request);
    Flux<DataPlatformRow> rows(final QueryId queryId, final PageRequest pageRequest);
    Mono<QueryStatus> status(final QueryId queryId);
    Mono<CancellationReceipt> cancel(final QueryId queryId);
}
