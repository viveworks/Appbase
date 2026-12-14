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

package com.viveworks.appbase.client.cloud.core.credential;

import com.viveworks.appbase.client.cloud.core.error.CloudClientException;

/**
 * Thrown by a {@link CloudCredentialResolver} that has nothing for the requested reference. Same
 * sanctioned-construction contract as its parent {@link CloudClientException} (free-text
 * constructor is {@code protected}; only the named static factory below is public) -- {@code
 * protected} is reachable here because this class is itself a subclass, even though it lives in
 * a different package.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public class CloudCredentialResolutionException extends CloudClientException {

    private static final long serialVersionUID = 1L;

    protected CloudCredentialResolutionException(final String message) {
        super(message);
    }

    public static CloudCredentialResolutionException notRegistered(final CloudCredentialReference reference) {
        return new CloudCredentialResolutionException("No credential registered for " + reference);
    }
}
