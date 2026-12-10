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

package com.viveworks.appbase.security.kms;

import com.viveworks.appbase.core.service.AppbaseService;

/**
 * Non-secret readiness and counter surface both {@code DefaultKeyManagementService} and
 * {@code DefaultReactiveKeyManagementService} implement, so one {@code JmxKeyManagementService} bean
 * can monitor whichever native style is bootstrapped.
 *
 * @author Claude
 * @since 1.0.0
 */
public interface KeyManagementServiceDiagnostics extends AppbaseService {
    /** Whether a provider leaf is currently attached and reachable for transport calls. */
    boolean isProviderReady();

    /** How many successful {@code rotate} calls this instance has observed since it started. */
    long getRotationCount();
}
