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

import com.viveworks.appbase.core.service.configuration.ConfigurationService;
import com.viveworks.appbase.core.service.jmx.AbstractAppbaseServiceMXBean;
import com.viveworks.appbase.core.service.log.LogService;

/**
 * Default implementation of {@link JmxKeyManagementServiceMXBean}, generic over whichever native
 * style — {@code DefaultKeyManagementService} or {@code DefaultReactiveKeyManagementService} — is
 * bootstrapped, since both implement {@link KeyManagementServiceDiagnostics}.
 *
 * @param <S> the concrete standard or reactive key-management service type
 * @author Claude
 * @since 1.0.0
 */
public class JmxKeyManagementService<S extends KeyManagementServiceDiagnostics>
        extends AbstractAppbaseServiceMXBean<S, DefaultKeyManagementServiceConfiguration>
        implements JmxKeyManagementServiceMXBean
{
    public JmxKeyManagementService(
            final LogService logService,
            final S appbaseService,
            final ConfigurationService configurationService)
    {
        super(logService, appbaseService, DefaultKeyManagementServiceConfiguration.class, configurationService);
    }

    @Override
    public boolean isProviderReady() {
        return appbaseService.isProviderReady();
    }

    @Override
    public long getRotationCount() {
        return appbaseService.getRotationCount();
    }
}
