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

package com.viveworks.appbase.ai.governance;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatRole;
import com.viveworks.appbase.ai.FinishReason;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.TokenUsage;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultChatRedactorTest {

    private static final String PII = "Email jane@example.com, phone +1 416-555-0199, " +
            "SSN 123-45-6789, api_key=raw-secret; keep this sentence.";
    private static final DefaultChatRedactor REDACTOR =
            new DefaultChatRedactor(Set.of("safe-note"));

    @Test
    void test_AC3294_1_seededPiiIsRedactedAcrossEveryStructuredPath() {
        final ChatRequest request = new ChatRequest("request-1", "model-1",
                List.of(new ChatMessage(ChatRole.USER, PII, Map.of(
                        "safe-note", PII, "authorization", "Bearer raw-token"))),
                Map.of("safe-note", PII, "password", "raw-secret"));
        final ChatResponse response = new ChatResponse("request-1",
                new ChatMessage(ChatRole.ASSISTANT, PII, Map.of("safe-note", PII)),
                FinishReason.STOP, new TokenUsage(3, 5), Map.of("safe-note", PII));
        final ChatChunk chunk = new ChatChunk("request-1", 0, PII,
                Optional.empty(), Optional.empty(), Map.of("safe-note", PII));

        assertSelectiveRedaction(REDACTOR.redactRequest(request).messages().get(0).content());
        assertSelectiveRedaction(REDACTOR.redactRequest(request).metadata().get("safe-note"));
        assertFalse(REDACTOR.redactRequest(request).metadata().containsKey("password"));
        assertFalse(REDACTOR.redactRequest(request).messages().get(0).metadata()
                .containsKey("authorization"));
        assertSelectiveRedaction(REDACTOR.redactResponse(response).message().content());
        assertSelectiveRedaction(REDACTOR.redactChunk(chunk).content());
    }

    @Test
    void test_AC3294_2_unsafeFailuresAreReplacedWithoutCauseOrRawText() {
        final IllegalStateException unsafe =
                new IllegalStateException("provider leaked jane@example.com and raw-secret");
        unsafe.initCause(new IllegalArgumentException("cause raw-secret"));
        unsafe.addSuppressed(new IllegalStateException("suppressed jane@example.com"));

        final RuntimeException safe = REDACTOR.redactFailure(unsafe);

        assertInstanceOf(ChatRedactionException.class, safe);
        assertEquals("chat content could not be released safely", safe.getMessage());
        assertNull(safe.getCause());
        assertEquals(0, safe.getSuppressed().length);
        assertNotSame(unsafe, safe);
        assertFalse(safe.toString().contains("jane@example.com"));
        assertFalse(safe.toString().contains("raw-secret"));

        final ChatProviderException providerFailure = new ChatProviderException(
                "jane@example.com", ChatErrorCode.UNKNOWN, RetryDirective.nonRetryable());
        providerFailure.initCause(new IllegalStateException("cause raw-secret"));
        providerFailure.addSuppressed(new IllegalStateException("suppressed jane@example.com"));
        final ChatProviderException safeProvider = assertInstanceOf(ChatProviderException.class,
                REDACTOR.redactFailure(providerFailure));
        assertNotSame(providerFailure, safeProvider);
        assertNull(safeProvider.getCause());
        assertEquals(0, safeProvider.getSuppressed().length);
        assertEquals("redacted-provider", safeProvider.provider());
        assertEquals(ChatErrorCode.UNKNOWN, safeProvider.errorCode());
    }

    @Test
    void test_AC3294_1_providerKeysJwtPemAndUnformattedPhonesAreRedacted() {
        final String content = "key sk-abcdefghijklmnop jwt " +
                "eyJabcd.abcdefgh.ijklmnop phone 4165550199 pem " +
                "-----BEGIN PRIVATE KEY-----secret-body-----END PRIVATE KEY----- safe";
        final ChatMessage message = new ChatMessage(ChatRole.USER, content, Map.of());
        final String safe = REDACTOR.redactRequest(new ChatRequest("request-1", "model-1",
                List.of(message), Map.of())).messages().get(0).content();

        assertTrue(safe.contains("[REDACTED_PROVIDER_KEY]"));
        assertTrue(safe.contains("[REDACTED_JWT]"));
        assertTrue(safe.contains("[REDACTED_PHONE]"));
        assertTrue(safe.contains("[REDACTED_PEM]"));
        assertTrue(safe.contains("safe"));
        assertFalse(safe.contains("sk-abcdefghijklmnop"));
        assertFalse(safe.contains("eyJabcd.abcdefgh.ijklmnop"));
        assertFalse(safe.contains("4165550199"));
        assertFalse(safe.contains("secret-body"));
    }

    @Test
    void test_AC3294_2_streamRequestIdentityUsesRawEqualityBeforeRedaction() {
        final ChatStreamRedactor stream = REDACTOR.newStreamRedactor();
        final List<ChatChunk> first = stream.redact(new ChatChunk("alice@example.com", 0,
                "safe content ", Optional.empty(), Optional.empty(), Map.of()));

        assertEquals(1, first.size());
        assertEquals("[REDACTED_EMAIL]", first.get(0).requestId());
        assertFalse(first.get(0).toString().contains("alice@example.com"));

        final ChatRedactionException collision = assertThrows(ChatRedactionException.class,
                () -> stream.redact(new ChatChunk("bob@example.com", 1, "more safe content ",
                        Optional.empty(), Optional.empty(), Map.of())));
        assertFalse(collision.toString().contains("alice@example.com"));
        assertFalse(collision.toString().contains("bob@example.com"));
        assertTrue(stream.complete().isEmpty());
    }

    @Test
    void test_AC3294_1_metadataKeyAllowlistIsBoundedAndRejectsUnsafeKeys() {
        final Set<String> atLimit = IntStream.range(0, DefaultChatRedactor.MAX_METADATA_KEYS)
                .mapToObj(index -> "key-" + index)
                .collect(Collectors.toSet());
        final Set<String> tooMany = IntStream.range(0, DefaultChatRedactor.MAX_METADATA_KEYS + 1)
                .mapToObj(index -> "key-" + index)
                .collect(Collectors.toSet());

        new DefaultChatRedactor(atLimit);
        assertThrows(IllegalArgumentException.class, () -> new DefaultChatRedactor(tooMany));
        for (String unsafe : List.of("", "bad/key", "alice@example.com", "authorization", "api-key",
                "customer-token-count", "request-id", "content", "sk-abcdefghijklmnop",
                "123-45-6789", "416-555-0199", "4111-1111-1111-1111", "a".repeat(65)))
        {
            final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> new DefaultChatRedactor(Set.of(unsafe)));
            assertEquals("allowedMetadataKeys contains an unsafe key", failure.getMessage());
        }
    }

    @Test
    void test_AC3294_1_metadataValuesAreRedactedAndConfigurationMutationCannotExpandKeys() {
        final Set<String> mutableKeys = new HashSet<>(Set.of("safe-note"));
        final DefaultChatRedactor redactor = new DefaultChatRedactor(mutableKeys);
        mutableKeys.add("later-key");
        final ChatRequest request = new ChatRequest("request-1", "model-1",
                List.of(new ChatMessage(ChatRole.USER, "safe", Map.of())),
                Map.of("safe-note", PII, "later-key", PII));

        final Map<String, String> safe = redactor.redactRequest(request).metadata();
        assertEquals(Set.of("safe-note"), safe.keySet());
        assertSelectiveRedaction(safe.get("safe-note"));
    }

    private static void assertSelectiveRedaction(final String safe) {
        assertTrue(safe.contains("[REDACTED_EMAIL]"));
        assertTrue(safe.contains("[REDACTED_PHONE]"));
        assertTrue(safe.contains("[REDACTED_SSN]"));
        assertTrue(safe.contains("api_key=[REDACTED_SECRET]"));
        assertTrue(safe.contains("keep this sentence."));
        assertFalse(safe.contains("jane@example.com"));
        assertFalse(safe.contains("416-555-0199"));
        assertFalse(safe.contains("123-45-6789"));
        assertFalse(safe.contains("raw-secret"));
    }
}
