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

import java.util.Objects;
import java.util.Optional;

/** A portable alias, optionally pinned to an opaque key version. */
public record KeyReference(KeyAlias alias, Optional<KeyVersion> version) {
    public KeyReference {
        Objects.requireNonNull(alias, "alias");
        version = Objects.requireNonNull(version, "version");
    }

    /** Creates an alias reference resolved at invocation time. */
    public static KeyReference alias(final KeyAlias alias) {
        return new KeyReference(alias, Optional.empty());
    }

    /** Creates a version-pinned reference. */
    public static KeyReference version(final KeyAlias alias, final KeyVersion version) {
        return new KeyReference(alias, Optional.of(Objects.requireNonNull(version, "version")));
    }
}
