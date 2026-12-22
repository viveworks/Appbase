/*
* Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0.
 */
package com.viveworks.appbase.ai.blocking;

import com.viveworks.appbase.client.core.AppbaseClientServiceConfiguration;

import java.util.Set;

/**
 * Default and keyed blocking model-deployment configuration.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface BlockingChatModelClientServiceConfiguration extends AppbaseClientServiceConfiguration {
    DefaultBlockingChatModelClientIntegrationServiceConfiguration
    getDefaultDefaultBlockingChatModelClientIntegrationServiceConfiguration();
    Set<DefaultBlockingChatModelClientIntegrationServiceConfiguration>
    getKeyedDefaultBlockingChatModelClientIntegrationServiceConfigurations();
    BlockingChatModelClientIntegrationServiceConfiguration configurationFor(String deploymentName);
}
