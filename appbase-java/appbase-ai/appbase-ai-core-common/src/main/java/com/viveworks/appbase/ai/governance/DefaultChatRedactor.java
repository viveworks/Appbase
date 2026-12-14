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
import com.viveworks.appbase.ai.ChatMessage;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Selective PII and secret redactor. Metadata is deny-by-default and only explicitly allow-listed
 * keys survive; allowed values are still redacted.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class DefaultChatRedactor implements ChatRedactor {

    static final int MAX_STREAM_CANDIDATE_LENGTH = 512;
    static final int MAX_METADATA_KEYS = 32;

    private static final Pattern EMAIL = Pattern.compile(
            "(?i)(?<![\\w.+-])[\\w.!#$%&'*+/=?^`{|}~-]+@[a-z0-9.-]+\\.[a-z]{2,}(?![\\w.-])");
    private static final Pattern SSN = Pattern.compile("(?<!\\d)\\d{3}-\\d{2}-\\d{4}(?!\\d)");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\w)(?:(?:\\+?\\d{1,3}[ .-]?)?(?:\\(?\\d{3}\\)?[ .-]?)\\d{3}[ .-]\\d{4}" +
                    "|(?:\\+?1)?\\d{10})(?!\\w)");
    private static final Pattern CARD = Pattern.compile(
            "(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)");
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(Bearer\\s+)[^\\s,;]+");
    private static final Pattern NAMED_SECRET = Pattern.compile(
            "(?i)\\b(api[_-]?key|secret|token|password)\\s*[:=]\\s*[^\\s,;]+");
    private static final Pattern OPEN_SECRET = Pattern.compile(
            "(?i)\\b(?:Bearer\\s+|(?:api[_-]?key|secret|token|password)\\s*[:=]\\s*)[^\\s,;]*$");
    private static final Pattern PROVIDER_KEY = Pattern.compile(
            "(?i)(?<![a-z0-9])sk-[a-z0-9_-]{8,}(?![a-z0-9_-])");
    private static final Pattern JWT = Pattern.compile(
            "(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]{2,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}" +
                    "(?![A-Za-z0-9_-])");
    private static final Pattern PEM = Pattern.compile(
            "-----BEGIN ([A-Z0-9 ]+)-----[\\s\\S]*?-----END \\1-----");
    private static final Pattern METADATA_KEY = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final Pattern SENSITIVE_METADATA_KEY = Pattern.compile(
            "(?i)(authorization|cookie|credential|password|passwd|secret|token|api[-_.]?key|" +
                    "private[-_.]?key|request[-_.]?id|prompt|completion|response|error|header)");
    private static final Set<String> RESERVED_METADATA_KEYS = Set.of(
            "model", "messages", "content", "role", "finishreason", "finish-reason",
            "finish_reason", "usage", "metadata");

    private final Set<String> allowedMetadataKeys;

    /** Creates a policy which drops all metadata. */
    public DefaultChatRedactor() {
        this(Set.of());
    }

    /**
     * Creates a policy with a bounded metadata-key allow-list.
     *
     * @param allowedMetadataKeys metadata keys permitted across the boundary
     */
    public DefaultChatRedactor(final Set<String> allowedMetadataKeys) {
        this.allowedMetadataKeys = validateMetadataKeys(allowedMetadataKeys);
    }

    @Override
    public ChatRequest redactRequest(final ChatRequest request) {
        if (request == null) {
            throw new ChatRedactionException();
        }
        final List<ChatMessage> messages = request.messages().stream()
                .map(this::redactMessage)
                .toList();
        return new ChatRequest(redactText(request.requestId()), redactText(request.model()), messages,
                redactMetadata(request.metadata()));
    }

    @Override
    public ChatResponse redactResponse(final ChatResponse response) {
        if (response == null) {
            throw new ChatRedactionException();
        }
        return new ChatResponse(redactText(response.requestId()), redactMessage(response.message()),
                response.finishReason(), response.usage(), redactMetadata(response.metadata()));
    }

    @Override
    public ChatChunk redactChunk(final ChatChunk chunk) {
        if (chunk == null) {
            throw new ChatRedactionException();
        }
        return new ChatChunk(redactText(chunk.requestId()), chunk.sequence(), redactText(chunk.content()),
                chunk.finishReason(), chunk.usage(), redactMetadata(chunk.metadata()));
    }

    @Override
    public RuntimeException redactFailure(final Throwable failure) {
        if (failure instanceof ChatProviderException providerFailure) {
            return new ChatProviderException("redacted-provider", providerFailure.errorCode(),
                    providerFailure.retryDirective());
        }
        return new ChatRedactionException();
    }

    @Override
    public ChatStreamRedactor newStreamRedactor() {
        return new StatefulStreamRedactor();
    }

    private ChatMessage redactMessage(final ChatMessage message) {
        return new ChatMessage(message.role(), redactText(message.content()),
                redactMetadata(message.metadata()));
    }

    private Map<String, String> redactMetadata(final Map<String, String> metadata) {
        final Map<String, String> safe = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            if (allowedMetadataKeys.contains(key)) {
                safe.put(key, redactText(value));
            }
        });
        return Map.copyOf(safe);
    }

    private static Set<String> validateMetadataKeys(final Set<String> keys) {
        if (keys == null || keys.size() > MAX_METADATA_KEYS) {
            throw new IllegalArgumentException("allowedMetadataKeys must be present and bounded");
        }
        for (String key : keys) {
            if (key == null || !METADATA_KEY.matcher(key).matches() ||
                    SENSITIVE_METADATA_KEY.matcher(key).find() ||
                    !redactText(key).equals(key) ||
                    RESERVED_METADATA_KEYS.contains(key.toLowerCase(Locale.ROOT)))
            {
                throw new IllegalArgumentException("allowedMetadataKeys contains an unsafe key");
            }
        }
        return Set.copyOf(keys);
    }

    private static String redactText(final String value) {
        String safe = PEM.matcher(value).replaceAll("[REDACTED_PEM]");
        safe = PROVIDER_KEY.matcher(safe).replaceAll("[REDACTED_PROVIDER_KEY]");
        safe = JWT.matcher(safe).replaceAll("[REDACTED_JWT]");
        safe = EMAIL.matcher(safe).replaceAll("[REDACTED_EMAIL]");
        safe = SSN.matcher(safe).replaceAll("[REDACTED_SSN]");
        safe = PHONE.matcher(safe).replaceAll("[REDACTED_PHONE]");
        safe = CARD.matcher(safe).replaceAll("[REDACTED_PAYMENT_CARD]");
        safe = BEARER.matcher(safe).replaceAll("$1[REDACTED_TOKEN]");
        return NAMED_SECRET.matcher(safe).replaceAll("$1=[REDACTED_SECRET]");
    }

    private static int possibleSensitiveSuffixStart(final String value) {
        final List<Integer> starts = new ArrayList<>();
        starts.add(trailingEmailCandidateStart(value));
        starts.add(trailingNumericCandidateStart(value));
        starts.add(openSecretStart(value));
        starts.add(openPemStart(value));
        return starts.stream().filter(index -> index >= 0).min(Integer::compareTo)
                .orElse(value.length());
    }

    private static int trailingEmailCandidateStart(final String value) {
        int index = value.length();
        while (index > 0 && isEmailCandidateCharacter(value.charAt(index - 1))) {
            index--;
        }
        return index == value.length() ? -1 : index;
    }

    private static boolean isEmailCandidateCharacter(final char value) {
        return Character.isLetterOrDigit(value) || ".!#$%&'*+/=?^_`{|}~@-".indexOf(value) >= 0;
    }

    private static int trailingNumericCandidateStart(final String value) {
        int index = value.length();
        boolean digit = false;
        while (index > 0) {
            final char current = value.charAt(index - 1);
            if (Character.isDigit(current)) {
                digit = true;
                index--;
            } else if ("+(). -".indexOf(current) >= 0) {
                index--;
            } else {
                break;
            }
        }
        return digit ? index : -1;
    }

    private static int openSecretStart(final String value) {
        final java.util.regex.Matcher matcher = OPEN_SECRET.matcher(value);
        return matcher.find() ? matcher.start() : -1;
    }

    private static int openPemStart(final String value) {
        final int start = value.lastIndexOf("-----BEGIN ");
        if (start < 0) {
            return -1;
        }
        final java.util.regex.Matcher complete = PEM.matcher(value.substring(start));
        if (!complete.find() || complete.end() == value.length() - start) {
            return start;
        }
        return -1;
    }

    private final class StatefulStreamRedactor implements ChatStreamRedactor {
        private String retained = "";
        private String rawRequestId;
        private String requestId;
        private long nextSequence;
        private Map<String, String> lastMetadata = Map.of();
        private boolean initialized;
        private boolean terminated;

        @Override
        public List<ChatChunk> redact(final ChatChunk chunk) {
            if (chunk == null || terminated) {
                throw new ChatRedactionException();
            }
            if (!initialized) {
                rawRequestId = chunk.requestId();
                requestId = redactText(rawRequestId);
                nextSequence = chunk.sequence();
                initialized = true;
            } else if (!rawRequestId.equals(chunk.requestId())) {
                clear();
                throw new ChatRedactionException();
            }
            lastMetadata = redactMetadata(chunk.metadata());
            final String combined = retained + chunk.content();
            if (chunk.finishReason().isPresent()) {
                terminated = true;
                retained = "";
                rawRequestId = null;
                return List.of(new ChatChunk(requestId, nextSequence, redactText(combined),
                        chunk.finishReason(), chunk.usage(), lastMetadata));
            }

            final int suffixStart = possibleSensitiveSuffixStart(combined);
            final String candidate = combined.substring(suffixStart);
            if (candidate.length() > MAX_STREAM_CANDIDATE_LENGTH) {
                clear();
                throw new ChatRedactionException();
            }
            final String releasable = combined.substring(0, suffixStart);
            if (releasable.isBlank()) {
                retained = combined;
                if (retained.length() > MAX_STREAM_CANDIDATE_LENGTH) {
                    clear();
                    throw new ChatRedactionException();
                }
                return List.of();
            }
            retained = candidate;
            return List.of(new ChatChunk(requestId, nextSequence++, redactText(releasable),
                    Optional.empty(), Optional.empty(), lastMetadata));
        }

        @Override
        public List<ChatChunk> complete() {
            if (terminated) {
                return List.of();
            }
            clear();
            throw new ChatRedactionException();
        }

        @Override
        public void cancel() {
            clear();
        }

        private void clear() {
            retained = "";
            rawRequestId = null;
            requestId = null;
            nextSequence = 0;
            lastMetadata = Map.of();
            initialized = false;
            terminated = true;
        }
    }
}
