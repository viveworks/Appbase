/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/navaneeth-mysore/Appbase).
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

package com.viveworks.appbase.client.cloud.serverless.invoke;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.core.AppbaseRuntimeException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FunctionRefTest {

    @Test
    void construct_awsWithDirect_succeeds() {
        final FunctionRef ref = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
        assertEquals(CloudProvider.AWS, ref.getProvider());
        assertEquals(InvocationKind.DIRECT, ref.getInvocationKind());
        assertEquals("my-function", ref.getSelector());
    }

    @Test
    void construct_gcpWithHttpTriggered_succeeds() {
        final FunctionRef ref = new FunctionRef(CloudProvider.GCP, InvocationKind.HTTP_TRIGGERED, "my-function");
        assertEquals(CloudProvider.GCP, ref.getProvider());
    }

    @Test
    void construct_awsWithHttpTriggered_rejectedAsUnsupportedKind() {
        assertThrows(IllegalArgumentException.class,
                () -> new FunctionRef(CloudProvider.AWS, InvocationKind.HTTP_TRIGGERED, "my-function"));
    }

    @Test
    void construct_gcpWithDirect_rejectedAsUnsupportedKind() {
        assertThrows(IllegalArgumentException.class,
                () -> new FunctionRef(CloudProvider.GCP, InvocationKind.DIRECT, "my-function"));
    }

    @Test
    void construct_azureWithDirect_rejectedAsUnsupportedKind() {
        assertThrows(IllegalArgumentException.class,
                () -> new FunctionRef(CloudProvider.AZURE, InvocationKind.DIRECT, "my-function"));
    }

    @Test
    void construct_nullProvider_failsClosed() {
        assertThrows(AppbaseRuntimeException.class,
                () -> new FunctionRef(null, InvocationKind.DIRECT, "my-function"));
    }

    @Test
    void construct_blankSelector_failsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, ""));
    }

    @Test
    void construct_selectorWithDisallowedCharacters_failsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "arn:aws:lambda:us-east-1:123:function:f"));
    }

    @Test
    void equals_sameFields_areEqual() {
        final FunctionRef a = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
        final FunctionRef b = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    void equals_differentSelector_areNotEqual() {
        final FunctionRef a = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
        final FunctionRef b = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "other-function");
        assertFalse(a.equals(b));
    }

    @Test
    void toString_namesEveryField() {
        final FunctionRef ref = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
        final String rendered = ref.toString();
        assertTrue(rendered.contains("AWS"));
        assertTrue(rendered.contains("DIRECT"));
        assertTrue(rendered.contains("my-function"));
    }
}
