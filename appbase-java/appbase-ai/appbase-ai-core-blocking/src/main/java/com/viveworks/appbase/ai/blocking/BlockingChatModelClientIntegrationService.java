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

/**
 * Owns one configured blocking provider connection and its neutral model leaf.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public interface BlockingChatModelClientIntegrationService extends AutoCloseable {
    BlockingChatModel getClient();
    BlockingChatModelClientIntegrationServiceConfiguration getConfiguration();
    @Override void close();
}
