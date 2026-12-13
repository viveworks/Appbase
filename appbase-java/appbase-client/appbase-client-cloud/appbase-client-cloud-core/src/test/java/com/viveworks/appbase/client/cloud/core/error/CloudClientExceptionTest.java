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

package com.viveworks.appbase.client.cloud.core.error;

import com.viveworks.appbase.client.cloud.core.CloudProvider;
import com.viveworks.appbase.client.cloud.core.client.CloudClientFactory;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredential;
import com.viveworks.appbase.client.cloud.core.credential.CloudCredentialReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
class CloudClientExceptionTest {

    private static final CloudCredentialReference REFERENCE =
            new CloudCredentialReference(CloudProvider.AWS, "tenant-1", "ref-1");

    @Test
    void forOperationMessageNamesTheOperationAndTheReferenceButNeverASecret() {
        final CloudClientException exception =
                CloudClientException.forOperation("putObject", REFERENCE, new IOException("boom"));

        Assertions.assertTrue(exception.getMessage().contains("putObject"));
        Assertions.assertTrue(exception.getMessage().contains("tenant-1"));
        Assertions.assertSame(IOException.class, exception.getCause().getClass());
    }

    @Test
    void forOperationRejectsBlankOperationNameAndNullReference() {
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudClientException.forOperation("", REFERENCE, new IOException()));
        Assertions.assertThrows(RuntimeException.class,
                () -> CloudClientException.forOperation("op", null, new IOException()));
    }

    /**
     * Structural proof for the N01 AC's "reject raw credential values": no public method
     * anywhere on {@link CloudClientException} or {@link CloudClientFactory} declares a
     * {@link CloudCredential} parameter. If a future edit ever adds one (e.g. an overload that
     * takes a resolved credential directly, to "simplify" building a message), this test fails
     * at that edit, not later when something actually leaks.
     */
    @Test
    void neitherCloudClientExceptionNorCloudClientFactoryEverAcceptsARawCloudCredentialParameter() {
        assertNoPublicMethodAcceptsCloudCredential(CloudClientException.class);
        assertNoPublicMethodAcceptsCloudCredential(CloudClientFactory.class);
    }

    private static void assertNoPublicMethodAcceptsCloudCredential(final Class<?> type) {
        for (final Method method : type.getMethods()) {
            for (final Class<?> parameterType : method.getParameterTypes()) {
                Assertions.assertNotEquals(CloudCredential.class, parameterType,
                        type.getName() + "#" + method.getName() + " must not accept a raw CloudCredential");
            }
        }
    }

    /**
     * H3 fix: the only way to build this type (or a subclass, in another package) from the
     * outside is {@link #forOperation}. No constructor is public, so there is no free-text
     * entry point a leaf could use to smuggle secret material into the message.
     */
    @Test
    void noConstructorIsPublic() {
        for (final Constructor<?> constructor : CloudClientException.class.getDeclaredConstructors()) {
            Assertions.assertFalse(Modifier.isPublic(constructor.getModifiers()),
                    "CloudClientException must not have a public constructor: " + constructor);
        }
    }

    @Test
    void forOperationMessageNeverContainsTheCausesOwnMessage() {
        final String sentinelSecret = "sk-sentinel-secret-should-never-appear-anywhere";
        final CloudClientException exception =
                CloudClientException.forOperation("putObject", REFERENCE, new IOException(sentinelSecret));

        Assertions.assertFalse(exception.getMessage().contains(sentinelSecret));
    }

    @Test
    void forOperationMessageIsBuiltOnlyFromTheOperationNameAndTheReferenceToString() {
        final CloudClientException exception = CloudClientException.forOperation("putObject", REFERENCE, null);
        Assertions.assertEquals("Cloud operation 'putObject' failed for " + REFERENCE, exception.getMessage());
    }
}
