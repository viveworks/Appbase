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

import java.util.Arrays;
import java.util.Objects;

/** A bounded plaintext secret whose backing bytes can be explicitly zeroized. */
public final class DestroyableSecret implements AutoCloseable {
    private static final int MAX_BYTES = 65_536;
    private byte[] bytes;
    private boolean destroyed;

    private DestroyableSecret(final byte[] bytes) {
        this.bytes = bytes;
    }

    /** Copies a bounded secret into owned memory. */
    public static DestroyableSecret copyOf(final byte[] source) {
        Objects.requireNonNull(source, "source");
        if (source.length == 0 || source.length > MAX_BYTES) {
            throw new IllegalArgumentException("Secret length is outside the supported bounds");
        }
        return new DestroyableSecret(Arrays.copyOf(source, source.length));
    }

    /** Returns a defensive copy while the value remains live. */
    public synchronized byte[] copyBytes() {
        ensureLive();
        return Arrays.copyOf(bytes, bytes.length);
    }

    /** Reports whether explicit destruction has completed. */
    public synchronized boolean isDestroyed() {
        return destroyed;
    }

    /** Zeroizes the owned backing array. */
    @Override
    public synchronized void close() {
        if (!destroyed) {
            Arrays.fill(bytes, (byte) 0);
            destroyed = true;
        }
    }

    @Override
    public String toString() {
        return "DestroyableSecret[REDACTED]";
    }

    private void ensureLive() {
        if (destroyed) {
            throw new IllegalStateException("Secret has been destroyed");
        }
    }
}
