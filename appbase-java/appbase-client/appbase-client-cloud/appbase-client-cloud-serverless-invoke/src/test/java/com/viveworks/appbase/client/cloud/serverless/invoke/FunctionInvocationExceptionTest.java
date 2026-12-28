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
import com.viveworks.appbase.client.cloud.core.error.CloudClientException;
import com.viveworks.appbase.core.AppbaseRuntimeException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FunctionInvocationExceptionTest {

    private static final FunctionRef REF = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");

    @Test
    void forFunction_isACloudClientException() {
        final FunctionInvocationException exception =
                FunctionInvocationException.forFunction("invoke", REF, new RuntimeException("sdk failure"));
        assertTrue(exception instanceof CloudClientException);
    }

    @Test
    void forFunction_messageNamesTheOperationAndTheRef_butNeverTheCausesOwnMessage() {
        final RuntimeException cause = new RuntimeException("do not leak this");
        final FunctionInvocationException exception = FunctionInvocationException.forFunction("invoke", REF, cause);
        assertTrue(exception.getMessage().contains("invoke"));
        assertTrue(exception.getMessage().contains("my-function"));
        assertFalse(exception.getMessage().contains("do not leak this"));
    }

    @Test
    void forFunction_preservesTheCauseForDiagnosticChaining() {
        final RuntimeException cause = new RuntimeException("sdk failure");
        final FunctionInvocationException exception = FunctionInvocationException.forFunction("invoke", REF, cause);
        assertSame(cause, exception.getCause());
    }

    @Test
    void forFunction_nullRef_failsClosed() {
        assertThrows(AppbaseRuntimeException.class,
                () -> FunctionInvocationException.forFunction("invoke", null, new RuntimeException()));
    }

    @Test
    void forFunction_unsafeOperationName_failsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> FunctionInvocationException.forFunction("invoke this!", REF, new RuntimeException()));
    }
}
