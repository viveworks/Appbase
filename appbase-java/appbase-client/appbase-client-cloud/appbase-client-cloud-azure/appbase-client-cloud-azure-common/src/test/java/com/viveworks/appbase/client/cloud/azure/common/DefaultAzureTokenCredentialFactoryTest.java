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

package com.viveworks.appbase.client.cloud.azure.common;

import com.azure.core.credential.TokenCredential;
import com.azure.core.credential.TokenRequestContext;
import com.viveworks.appbase.core.AppbaseRuntimeException;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link DefaultAzureTokenCredentialFactory}.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class DefaultAzureTokenCredentialFactoryTest {

    @Test
    void obtainsIndependentCredentialsFromTheInjectedBuilder() {
        final AtomicInteger calls = new AtomicInteger();
        final DefaultAzureTokenCredentialFactory factory = new DefaultAzureTokenCredentialFactory(() -> {
            calls.incrementAndGet();
            return new TokenCredential() {
                @Override
                public Mono<com.azure.core.credential.AccessToken> getToken(final TokenRequestContext request) {
                    return Mono.empty();
                }
            };
        });

        final TokenCredential first = factory.getInstance();
        final TokenCredential second = factory.getInstance();

        assertNotSame(first, second);
        assertEquals(2, calls.get());
    }

    @Test
    void rejectsANullBuilder() {
        assertThrows(AppbaseRuntimeException.class, () -> new DefaultAzureTokenCredentialFactory(null));
    }

    @Test
    void rejectsANullCredentialFromTheBuilder() {
        final DefaultAzureTokenCredentialFactory factory = new DefaultAzureTokenCredentialFactory(() -> null);

        assertThrows(AppbaseRuntimeException.class, factory::getInstance);
    }
}
