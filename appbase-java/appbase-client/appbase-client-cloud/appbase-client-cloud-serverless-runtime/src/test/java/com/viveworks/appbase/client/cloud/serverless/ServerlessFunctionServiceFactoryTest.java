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

package com.viveworks.appbase.client.cloud.serverless;

import com.viveworks.appbase.bootstrap.client.ClientServiceOrder;
import com.viveworks.appbase.bootstrap.core.AppbaseCoreServices;
import com.viveworks.appbase.client.core.AppbaseClientCore;
import com.viveworks.appbase.core.AppbaseException;
import com.viveworks.appbase.core.service.configuration.ConfigurationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.Closeable;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServerlessFunctionServiceFactoryTest {

    /** Mock {@link AppbaseCoreServices} with a mock {@link ConfigurationService} stubbed. */
    private static AppbaseCoreServices mockCore(final ConfigurationService configurationService) {
        final AppbaseCoreServices core = mock(AppbaseCoreServices.class);
        when(core.getConfigurationService()).thenReturn(configurationService);
        return core;
    }

    @Test
    void constructor_nullFunctionFactory_failsClosed() {
        assertThrows(NullPointerException.class, () -> new ServerlessFunctionServiceFactory<>(null));
    }

    @Test
    void serviceType_returnsServerlessFunctionLifecycleClass() {
        final ServerlessFunctionServiceFactory<String, String> factory =
                new ServerlessFunctionServiceFactory<>(() -> input -> input);
        assertEquals(ServerlessFunctionLifecycle.class, factory.serviceType());
    }

    @Test
    void initializationOrder_isAboveEveryBuiltInClientService() {
        final ServerlessFunctionServiceFactory<String, String> factory =
                new ServerlessFunctionServiceFactory<>(() -> input -> input);
        for (final ClientServiceOrder builtIn : ClientServiceOrder.values()) {
            assertTrue(factory.initializationOrder() > builtIn.order(),
                    "this profile depends on no other client service, so it must not be ordered " +
                    "ahead of any built-in one: " + builtIn);
        }
    }

    @Test
    void registerConfiguration_registersDefault_whenAbsent() {
        final ConfigurationService configurationService = mock(ConfigurationService.class);
        when(configurationService.getTypedConfiguration(ServerlessFunctionConfiguration.class)).thenReturn(null);
        final ServerlessFunctionServiceFactory<String, String> factory =
                new ServerlessFunctionServiceFactory<>(() -> input -> input);

        factory.registerConfiguration(mockCore(configurationService));

        verify(configurationService).putTypedConfiguration(eq(ServerlessFunctionConfiguration.class), any());
    }

    @Test
    void registerConfiguration_doesNotOverride_whenAlreadyPresent() {
        final ConfigurationService configurationService = mock(ConfigurationService.class);
        final ServerlessFunctionConfiguration existing =
                ServerlessFunctionConfiguration.builder().closeTimeout(Duration.ofSeconds(3)).build();
        when(configurationService.getTypedConfiguration(ServerlessFunctionConfiguration.class)).thenReturn(existing);
        final ServerlessFunctionServiceFactory<String, String> factory =
                new ServerlessFunctionServiceFactory<>(() -> input -> input);

        factory.registerConfiguration(mockCore(configurationService));

        verify(configurationService, never()).putTypedConfiguration(eq(ServerlessFunctionConfiguration.class), any());
    }

    @Test
    void create_missingConfiguration_failsClosedWithoutRunningTheBootstrapFactory() {
        final ConfigurationService configurationService = mock(ConfigurationService.class);
        when(configurationService.getTypedConfiguration(ServerlessFunctionConfiguration.class)).thenReturn(null);
        final AtomicInteger functionFactoryCalls = new AtomicInteger();
        final ServerlessFunctionServiceFactory<String, String> factory =
                new ServerlessFunctionServiceFactory<>(() -> {
                    functionFactoryCalls.incrementAndGet();
                    return input -> input;
                });

        assertThrows(AppbaseException.class,
                () -> factory.create(mockCore(configurationService), mock(AppbaseClientCore.class)));
        assertEquals(0, functionFactoryCalls.get(),
                "selection must fail closed before the bootstrap factory is ever run");
    }

    @Test
    @Timeout(10)
    void create_withResolvedConfiguration_threadsItsCloseTimeoutIntoTheManagedInstance() throws Exception {
        final ConfigurationService configurationService = mock(ConfigurationService.class);
        final ServerlessFunctionConfiguration resolved =
                ServerlessFunctionConfiguration.builder().closeTimeout(Duration.ofMillis(50)).build();
        when(configurationService.getTypedConfiguration(ServerlessFunctionConfiguration.class)).thenReturn(resolved);

        class HangingCloseable implements AppbaseFunction<String, String>, Closeable {
            @Override
            public String handle(final String input) {
                return input;
            }

            @Override
            public void close() throws IOException {
                try {
                    Thread.sleep(60_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        final ServerlessFunctionServiceFactory<String, String> factory =
                new ServerlessFunctionServiceFactory<>(HangingCloseable::new);
        final ServerlessFunctionLifecycle<String, String> lifecycle =
                factory.create(mockCore(configurationService), mock(AppbaseClientCore.class));

        assertEquals("x", lifecycle.handle("x"), "the managed instance must genuinely run the supplied factory");
        // The resolved configuration's 50ms close bound, not the 10s default, must be the one
        // actually in effect -- proven by close() timing out far sooner than the default would.
        assertThrows(IOException.class, lifecycle::close);
    }
}
