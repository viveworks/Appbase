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

package com.viveworks.appbase.client.cloud.storage.dataplatform.classification;

import com.viveworks.appbase.client.cloud.storage.dataplatform.exception.StatementRejectedException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Conservative lexical classifier. It is intentionally not a provider dialect parser: anything
 * outside the two approved shapes is rejected before a driver sees it.
 *
 * @author Navaneeth Mysore G
 * @author Claude
 * @since 2.0.0
 */
public final class DefaultStatementClassifier implements StatementClassifier {
    private static final Set<String> FORBIDDEN = Set.of(
            "ALTER", "CALL", "COPY", "CREATE", "DELETE", "DESCRIBE", "DROP", "EXECUTE",
            "EXPLAIN", "GET", "GRANT", "INSERT", "MERGE", "PUT", "REPLACE", "REVOKE",
            "SHOW", "TRUNCATE", "UPDATE", "UPSERT", "USE");

    @Override
    public StatementClassification classify(final String sql) throws StatementRejectedException {
        final List<Token> tokens = tokenize(sql);
        if (tokens.isEmpty() || tokens.stream().anyMatch(token -> token.kind == Kind.SEMICOLON) ||
                tokens.stream().filter(token -> token.kind == Kind.WORD).anyMatch(token -> FORBIDDEN.contains(token.text)))
        {
            throw new StatementRejectedException();
        }
        if (tokens.get(0).isWord("SELECT")) {
            requireBalanced(tokens);
            return StatementClassification.SELECT;
        }
        if (tokens.get(0).isWord("WITH") && isWithSelect(tokens)) {
            return StatementClassification.WITH_SELECT;
        }
        throw new StatementRejectedException();
    }

    private static boolean isWithSelect(final List<Token> tokens) {
        int cursor = 1;
        if (cursor < tokens.size() && tokens.get(cursor).isWord("RECURSIVE")) {
            cursor++;
        }
        boolean sawCte = false;
        while (cursor < tokens.size()) {
            if (tokens.get(cursor).kind != Kind.WORD) {
                return false;
            }
            cursor++;
            if (cursor < tokens.size() && tokens.get(cursor).kind == Kind.LEFT) {
                cursor = afterBalanced(tokens, cursor);
                if (cursor < 0) {
                    return false;
                }
            }
            if (cursor >= tokens.size() || !tokens.get(cursor).isWord("AS")) {
                return false;
            }
            cursor++;
            if (cursor >= tokens.size() || tokens.get(cursor).kind != Kind.LEFT) {
                return false;
            }
            final int afterCte = afterBalanced(tokens, cursor);
            if (afterCte < 0 || !subqueryIsReadOnly(tokens, cursor + 1, afterCte - 1)) {
                return false;
            }
            sawCte = true;
            cursor = afterCte;
            if (cursor < tokens.size() && tokens.get(cursor).kind == Kind.COMMA) {
                cursor++;
                continue;
            }
            return sawCte && cursor < tokens.size() && tokens.get(cursor).isWord("SELECT") &&
                    balanced(tokens, cursor, tokens.size());
        }
        return false;
    }

    private static boolean subqueryIsReadOnly(final List<Token> tokens, final int start, final int end) {
        if (start >= end) {
            return false;
        }
        if (tokens.get(start).isWord("SELECT")) {
            return balanced(tokens, start, end);
        }
        return tokens.get(start).isWord("WITH") && isWithSelect(new ArrayList<>(tokens.subList(start, end)));
    }

    private static int afterBalanced(final List<Token> tokens, final int opening) {
        int depth = 0;
        for (int index = opening; index < tokens.size(); index++) {
            if (tokens.get(index).kind == Kind.LEFT) {
                depth++;
            } else if (tokens.get(index).kind == Kind.RIGHT && --depth == 0) {
                return index + 1;
            }
            if (depth < 0) {
                return -1;
            }
        }
        return -1;
    }

    private static void requireBalanced(final List<Token> tokens) {
        if (!balanced(tokens, 0, tokens.size())) {
            throw new StatementRejectedException();
        }
    }

    private static boolean balanced(final List<Token> tokens, final int start, final int end) {
        int depth = 0;
        for (int index = start; index < end; index++) {
            if (tokens.get(index).kind == Kind.LEFT) {
                depth++;
            } else if (tokens.get(index).kind == Kind.RIGHT && --depth < 0) {
                return false;
            }
        }
        return depth == 0;
    }

    private static List<Token> tokenize(final String sql) {
        if (sql == null || sql.isBlank()) {
            throw new StatementRejectedException();
        }
        final List<Token> tokens = new ArrayList<>();
        int cursor = 0;
        while (cursor < sql.length()) {
            final char current = sql.charAt(cursor);
            if (Character.isWhitespace(current)) {
                cursor++;
            } else if ((current == '-' && cursor + 1 < sql.length() && sql.charAt(cursor + 1) == '-') ||
                    (current == '/' && cursor + 1 < sql.length() && sql.charAt(cursor + 1) == '*'))
            {
                throw new StatementRejectedException();
            } else if (current == '\'' || current == '"' || current == '`') {
                cursor = afterQuoted(sql, cursor, current);
                tokens.add(new Token(Kind.QUOTED, ""));
            } else if (Character.isLetter(current) || current == '_') {
                final int start = cursor++;
                while (cursor < sql.length() &&
                        (Character.isLetterOrDigit(sql.charAt(cursor)) || sql.charAt(cursor) == '_' ||
                                sql.charAt(cursor) == '$'))
                {
                    cursor++;
                }
                tokens.add(new Token(Kind.WORD, sql.substring(start, cursor).toUpperCase(Locale.ROOT)));
            } else {
                tokens.add(switch (current) {
                    case '(' -> new Token(Kind.LEFT, "(");
                    case ')' -> new Token(Kind.RIGHT, ")");
                    case ',' -> new Token(Kind.COMMA, ",");
                    case ';' -> new Token(Kind.SEMICOLON, ";");
                    default -> new Token(Kind.SYMBOL, Character.toString(current));
                });
                cursor++;
            }
        }
        return tokens;
    }

    private static int afterQuoted(final String sql, final int opening, final char quote) {
        int cursor = opening + 1;
        while (cursor < sql.length()) {
            if (sql.charAt(cursor) == quote) {
                if (cursor + 1 < sql.length() && sql.charAt(cursor + 1) == quote) {
                    cursor += 2;
                } else {
                    return cursor + 1;
                }
            } else if (sql.charAt(cursor) == '\\' && quote == '\'' && cursor + 1 < sql.length()) {
                cursor += 2;
            } else {
                cursor++;
            }
        }
        throw new StatementRejectedException();
    }

    private enum Kind { WORD, QUOTED, LEFT, RIGHT, COMMA, SEMICOLON, SYMBOL }
    private record Token(Kind kind, String text) {
        boolean isWord(final String word) { return kind == Kind.WORD && text.equals(word); }
    }
}
