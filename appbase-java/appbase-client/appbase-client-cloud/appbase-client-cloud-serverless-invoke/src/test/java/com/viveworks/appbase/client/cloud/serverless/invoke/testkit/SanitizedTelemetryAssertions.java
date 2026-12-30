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

package com.viveworks.appbase.client.cloud.serverless.invoke.testkit;

import org.junit.jupiter.api.Assertions;

/**
 * The N01 shared contract kit's "sanitized telemetry" half: one assertion a leaf's own test
 * (N02-N06) reuses unchanged against its own {@code toString()}/{@code getMessage()} output,
 * published here as this module's {@code tests} classifier jar (same mechanism as {@code
 * appbase-client-cloud-core}'s own {@code testkit}) so no leaf has to copy it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class SanitizedTelemetryAssertions {

    private SanitizedTelemetryAssertions() {
    }

    /**
     * Asserts that {@code telemetryBearing}'s own {@code toString()} contains none of {@code
     * forbiddenSubstrings} -- a blank or {@code null} entry is ignored, since it would trivially
     * "pass" without proving anything.
     *
     * @param telemetryBearing the object whose {@code toString()} a leaf might log/export
     * @param forbiddenSubstrings raw caller/provider data (a payload body, a metadata value, a
     *         cause's own message, a raw provider request id, ...) that must never appear in it
     */
    public static void assertNeverContains(final Object telemetryBearing, final String... forbiddenSubstrings) {
        Assertions.assertNotNull(telemetryBearing, "telemetryBearing");
        final String rendered = String.valueOf(telemetryBearing);
        for (final String forbidden : forbiddenSubstrings) {
            if (forbidden == null || forbidden.isEmpty()) {
                continue;
            }
            Assertions.assertFalse(rendered.contains(forbidden),
                    () -> telemetryBearing.getClass().getSimpleName() + ".toString() must never contain '" +
                            forbidden + "', but was: " + rendered);
        }
    }
}
