/*
* Copyright 2019 The original author or authors of Appbase
*
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package com.viveworks.appbase.ai.blocking;

import com.viveworks.appbase.client.core.AppbaseClientIntegrationServiceConfiguration;

import java.net.URI;
import java.time.Duration;

/**
 * Configuration for one named blocking model deployment.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface BlockingChatModelClientIntegrationServiceConfiguration
        extends AppbaseClientIntegrationServiceConfiguration {
    String getDeploymentName();
    String getProvider();
    String getModel();
    URI getEndpoint();
    String getCredentialsReference();
    Duration getRequestTimeout();
}
