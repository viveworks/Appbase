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

package com.viveworks.appbase.configwizard.configurations.prompt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.viveworks.appbase.client.service.firebase.app.configuration.DefaultFirebaseAppClientIntegrationServiceConfiguration;
import com.viveworks.appbase.configwizard.configurations.scan.ConfigClassInfo;
import com.viveworks.appbase.configwizard.configurations.scan.ConfigScanner;
import com.viveworks.appbase.core.bootstrap.DefaultAppbaseCoreBootstrapConfiguration;
import com.viveworks.appbase.core.service.configuration.DefaultConfigurationServiceConfiguration;
import com.viveworks.appbase.core.service.mediator.DefaultMediatorServiceConfiguration;
import com.viveworks.appbase.core.service.reactive.reactor.DefaultReactorServiceConfiguration;
import com.viveworks.appbase.core.service.tracer.configuration.DefaultTracerServiceConfiguration;
import com.viveworks.appbase.core.util.disruptor.configuration.DefaultDisruptorServiceConfiguration;
import com.viveworks.appbase.core.util.jackson.ObjectMapperConfigurator;
import com.viveworks.appbase.core.util.jackson.YamlUtil;
import org.junit.jupiter.api.Test;
import org.jline.terminal.Terminal;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link FieldPrompter} — introspect and buildFromMap.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 1.0.0
 */
class FieldPrompterTest {

    private final ConfigScanner scanner = new ConfigScanner();
    private final FieldPrompter prompter = new FieldPrompter(new ObjectMapper());

    @Test
    void introspect_redisConfig_returnsExpectedFields() {
        var info = scanner.scan().stream()
                .filter(c -> c.simpleName().contains("DefaultRedisClient"))
                .findFirst().orElseThrow();

        var fields = prompter.introspect(info);

        assertFalse(fields.isEmpty());
        // hostPortConfiguration must appear (it is a complex nested type)
        assertTrue(fields.stream().anyMatch(f -> "hostPortConfiguration".equals(f.name())));
        // at least one field must be recognised as a nested buildable type
        assertTrue(fields.stream().anyMatch(f -> f.nestedClass() != null));
        // database is @Nullable Integer — reference type, not required (required=false)
        assertFalse(fields.stream()
                .filter(f -> "database".equals(f.name()))
                .findFirst().orElseThrow().required());
    }

    @Test
    void buildFromMap_redisConfig_roundTrips() throws Exception {
        var info = scanner.scan().stream()
                .filter(c -> c.simpleName().contains("DefaultRedisClient"))
                .findFirst().orElseThrow();

        var fieldValues = new HashMap<String, Object>();
        fieldValues.put("hostPortConfiguration", Map.of("host", "myhost", "port", 1234));
        fieldValues.put("ssl", true);

        var built = prompter.buildFromMap(info, fieldValues);

        assertNotNull(built);
        // Verify the ssl field was populated from the input map
        ObjectMapper inspector = new ObjectMapper();
        JsonNode tree = inspector.valueToTree(built);
        assertTrue(tree.path("ssl").asBoolean(), "ssl field should be true");
    }

    @Test
    void introspect_firebaseConfig_usesCanonicalJacksonFactoryProperty() {
        var fields = prompter.introspect(firebaseInfo());

        assertTrue(fields.stream().anyMatch(
                field -> "useDefaultJacksonFactory".equals(field.name())));
        assertFalse(fields.stream().anyMatch(
                field -> "createJacksonFactory".equals(field.name())));
    }

    @Test
    void buildFromMap_firebaseJacksonFactoryFalse_succeeds() {
        var built = (DefaultFirebaseAppClientIntegrationServiceConfiguration)
                prompter.buildFromMap(firebaseInfo(),
                        Map.of("useDefaultJacksonFactory", false));

        assertFalse(built.isUseDefaultJacksonFactory());
    }

    @Test
    void firebaseJacksonFactoryProperty_yamlRoundTrips() throws Exception {
        ObjectMapper yamlMapper = YamlUtil.getYamlMapper();
        var built = (DefaultFirebaseAppClientIntegrationServiceConfiguration)
                prompter.buildFromMap(firebaseInfo(),
                        Map.of("useDefaultJacksonFactory", false));

        String yaml = yamlMapper.writeValueAsString(built);
        var roundTripped = yamlMapper.readValue(
                yaml, DefaultFirebaseAppClientIntegrationServiceConfiguration.class);

        assertFalse(roundTripped.isUseDefaultJacksonFactory());
        JsonNode yamlTree = yamlMapper.readTree(yaml);
        assertTrue(yamlTree.has("useDefaultJacksonFactory"));
        assertFalse(yamlTree.path("useDefaultJacksonFactory").asBoolean());
    }

    @Test
    void buildFromMap_mediatorRemovedQueueCapacity_succeeds() {
        ObjectMapper mapper = YamlUtil.getYamlMapper();
        var info = configInfo(DefaultMediatorServiceConfiguration.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> defaults = mapper.convertValue(info.defaultInstance(), Map.class);
        defaults.put("removedMessageQueueCapacity", 129);

        var built = (DefaultMediatorServiceConfiguration)
                prompter.buildFromMap(info, defaults);

        assertTrue(built.getRemovedMessageQueueCapacity() == 129);
        assertNotNull(built.getDefaultMessageQueuesConfiguration());
    }

    @Test
    void buildFromMap_reactorDefaultSchedulerSubtype_succeeds() {
        ObjectMapper mapper = YamlUtil.getYamlMapper();
        var info = configInfo(DefaultReactorServiceConfiguration.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> defaults = mapper.convertValue(
                info.defaultInstance(), Map.class);

        var built = (DefaultReactorServiceConfiguration)
                prompter.buildFromMap(info, defaults);

        assertNotNull(built.getSchedulerConfigurations());
        assertFalse(built.getSchedulerConfigurations().isEmpty());
        assertTrue(built.getSchedulerConfigurations().get(0).getClass()
                .getSimpleName().equals("MediatorExecutorServiceSchedulerConfiguration"));
    }

    @Test
    void test_AC4056_1_serviceShutdownTimeoutUsesBuilderDefaultAndRoundTrips() throws Exception {
        final var info = configInfo(DefaultAppbaseCoreBootstrapConfiguration.class);

        final var timeoutField = prompter.introspect(info).stream()
                .filter(field -> "serviceShutdownTimeoutMs".equals(field.name()))
                .findFirst()
                .orElseThrow();
        final var built = (DefaultAppbaseCoreBootstrapConfiguration)
                prompter.buildFromMap(info, Map.of());
        final String yaml = YamlUtil.getYamlMapper().writeValueAsString(built);

        assertEquals(5000L, timeoutField.defaultValue());
        assertEquals(5000L, built.getServiceShutdownTimeoutMs());
        assertEquals(5000L, YamlUtil.getYamlMapper().readTree(yaml)
                .path("serviceShutdownTimeoutMs").asLong());
    }

    @Test
    void test_AC4056_2_defaultExtractionDoesNotSerializeWholeParent() {
        final ObjectMapper serializationFailingMapper = new ObjectMapper() {
            @Override
            public <T extends JsonNode> T valueToTree(final Object fromValue) {
                throw new IllegalArgumentException("whole-parent serialization must not run");
            }
        };
        ObjectMapperConfigurator.configure(serializationFailingMapper);
        final var accessorPrompter = new FieldPrompter(serializationFailingMapper);
        final var info = configInfo(DefaultAppbaseCoreBootstrapConfiguration.class);

        final var timeoutField = accessorPrompter.introspect(info).stream()
                .filter(field -> "serviceShutdownTimeoutMs".equals(field.name()))
                .findFirst()
                .orElseThrow();

        assertEquals(5000L, timeoutField.defaultValue());
    }

    @Test
    void test_AC4056_3_missingNumericDefaultIsOmittedInsteadOfSyntheticZero() throws Exception {
        final var field = new FieldInfo(
                "count", int.class, "int", null, true, null, null, null);
        final var promptUtil = mock(com.viveworks.appbase.configwizard.menu.PromptUtil.class);
        final Map<String, Object> values = new LinkedHashMap<>();

        prompter.handleSimpleField(field, promptUtil, values);

        assertFalse(values.containsKey("count"));
        verifyNoInteractions(promptUtil);
    }

    @Test
    void test_AC4056_4_accessorFailureNamesClassAndProperty() {
        final var defaultInstance = new ThrowingDefaultConfig();
        final var info = new ConfigClassInfo(
                ThrowingDefaultConfig.class.getName(), ThrowingDefaultConfig.class.getSimpleName(),
                "", "", ThrowingDefaultConfig.class, defaultInstance);

        final var exception = assertThrows(IllegalArgumentException.class,
                () -> prompter.introspect(info));

        assertTrue(exception.getMessage().contains(
                ThrowingDefaultConfig.class.getName() + ".count"));
    }

    @Test
    void test_AC4056_5_polymorphicNestedDefaultIsOmittedAndRetained() throws Exception {
        final var info = configInfo(DefaultDisruptorServiceConfiguration.class);
        final var field = field(info, "waitStrategyConfiguration");
        final var promptUtil = mock(com.viveworks.appbase.configwizard.menu.PromptUtil.class);
        final Map<String, Object> values = new LinkedHashMap<>();

        prompter.handleNestedField(field, promptUtil, mock(org.jline.terminal.Terminal.class), values, 0);
        final var built = (DefaultDisruptorServiceConfiguration) prompter.buildFromMap(info, values);

        assertFalse(values.containsKey(field.name()));
        assertEquals(((DefaultDisruptorServiceConfiguration) info.defaultInstance())
                .getWaitStrategyConfiguration(), built.getWaitStrategyConfiguration());
    }

    @Test
    void test_AC4056_6_renamedBuilderNestedDefaultIsOmittedAndRetained() throws Exception {
        final var info = configInfo(DefaultConfigurationServiceConfiguration.class);
        final var field = field(info, "configurationAccessorSchedulableConfiguration");
        final var promptUtil = mock(com.viveworks.appbase.configwizard.menu.PromptUtil.class);
        final Map<String, Object> values = new LinkedHashMap<>();

        prompter.handleNestedField(field, promptUtil, mock(org.jline.terminal.Terminal.class), values, 0);
        final var built = (DefaultConfigurationServiceConfiguration) prompter.buildFromMap(info, values);

        assertFalse(values.containsKey(field.name()));
        assertEquals(((DefaultConfigurationServiceConfiguration) info.defaultInstance())
                .getConfigurationAccessorSchedulableConfiguration(),
                built.getConfigurationAccessorSchedulableConfiguration());
    }

    @Test
    void test_AC4056_7_polymorphicSchedulerCollectionDefaultIsOmittedAndRetained() throws Exception {
        final var info = configInfo(DefaultReactorServiceConfiguration.class);
        final var field = field(info, "schedulerConfigurations");
        final Map<String, Object> values = new LinkedHashMap<>();

        prompter.handleCollectionField(field,
                mock(com.viveworks.appbase.configwizard.menu.PromptUtil.class), terminal(), values, 0);
        final var built = (DefaultReactorServiceConfiguration) prompter.buildFromMap(info, values);

        assertFalse(values.containsKey(field.name()));
        assertEquals(((DefaultReactorServiceConfiguration) info.defaultInstance())
                .getSchedulerConfigurations(), built.getSchedulerConfigurations());
    }

    @Test
    void test_AC4056_8_polymorphicReporterCollectionDefaultIsOmittedAndRetained() throws Exception {
        final var info = configInfo(DefaultTracerServiceConfiguration.class);
        final var field = field(info, "jaegerReporterConfigurations");
        final Map<String, Object> values = new LinkedHashMap<>();

        prompter.handleCollectionField(field,
                mock(com.viveworks.appbase.configwizard.menu.PromptUtil.class), terminal(), values, 0);
        final var built = (DefaultTracerServiceConfiguration) prompter.buildFromMap(info, values);

        assertFalse(values.containsKey(field.name()));
        assertEquals(((DefaultTracerServiceConfiguration) info.defaultInstance())
                .getJaegerReporterConfigurations(), built.getJaegerReporterConfigurations());
    }

    private ConfigClassInfo firebaseInfo() {
        return configInfo(DefaultFirebaseAppClientIntegrationServiceConfiguration.class);
    }

    private FieldInfo field(final ConfigClassInfo info, final String name) {
        return prompter.introspect(info).stream()
                .filter(field -> name.equals(field.name()))
                .findFirst()
                .orElseThrow();
    }

    private Terminal terminal() {
        final var terminal = mock(Terminal.class);
        when(terminal.writer()).thenReturn(mock(PrintWriter.class));
        return terminal;
    }

    private ConfigClassInfo configInfo(final Class<?> configClass) {
        return scanner.scan().stream()
                .filter(info -> configClass.equals(info.configClass()))
                .findFirst()
                .orElseThrow();
    }

    static final class ThrowingDefaultConfig {
        public int getCount() {
            throw new IllegalStateException("unreadable default");
        }

        public void setCount(final int count) {
            // Jackson write property for the test fixture.
        }
    }
}
