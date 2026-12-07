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

package com.viveworks.appbase.solutions.hacluster;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** A consumer-replaceable single service descriptor in a {@link ServiceDescriptorSet}.
 * @author Navaneeth Mysore G
 * @param name stable, set-unique service name
 * @param image digest-pinned container reference (must contain {@code @sha256:}; a mutable tag,
 *        including {@code :latest} or no tag at all, is rejected by admission)
 * @param dependsOn names of other services in the same set that must exist and must not cycle
 * @param hasLivenessProbe whether a liveness probe is declared
 * @param hasReadinessProbe whether a readiness probe is declared
 * @param hasResourceRequests whether CPU/memory requests are declared
 * @param hasResourceLimits whether CPU/memory limits are declared
 * @param plainEnv non-secret-referenced environment variables; a value that looks like a literal
 *        credential (see {@link #looksLikeInlineSecret(String)}) is rejected by admission -- secret
 *        material belongs in a provider secret reference, never inline here
 */
public record ServiceDescriptor(
        String name,
        String image,
        Set<String> dependsOn,
        boolean hasLivenessProbe,
        boolean hasReadinessProbe,
        boolean hasResourceRequests,
        boolean hasResourceLimits,
        Map<String, String> plainEnv)
{
    private static final Pattern DIGEST_PIN = Pattern.compile("@sha256:[0-9a-f]{64}$");
    private static final Pattern INLINE_SECRET_LIKE = Pattern.compile(
            "(?i)(BEGIN [A-Z ]*PRIVATE KEY|password\\s*=|secret\\s*=|AKIA[0-9A-Z]{16})");

    public ServiceDescriptor {
        name = requireText(name, "name");
        image = requireText(image, "image");
        dependsOn = Set.copyOf(Objects.requireNonNull(dependsOn, "dependsOn"));
        plainEnv = Map.copyOf(Objects.requireNonNull(plainEnv, "plainEnv"));
    }

    static String requireText(final String value, final String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    /** @return true if {@link #image()} is not pinned to an immutable digest */
    public boolean hasMutableImage() {
        return !DIGEST_PIN.matcher(image).find();
    }

    /** @return the first plain-env value that looks like an inline credential, if any */
    public java.util.Optional<String> firstInlineSecretLikeKey() {
        return plainEnv.entrySet().stream()
                .filter(e -> looksLikeInlineSecret(e.getValue()))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    private static boolean looksLikeInlineSecret(final String value) {
        return value != null && INLINE_SECRET_LIKE.matcher(value).find();
    }
}
