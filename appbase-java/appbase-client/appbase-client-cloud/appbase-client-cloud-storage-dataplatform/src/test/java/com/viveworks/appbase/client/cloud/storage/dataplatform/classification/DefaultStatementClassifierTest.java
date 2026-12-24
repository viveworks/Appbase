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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** AC-first controls for the dependency-neutral fail-closed classifier. */
public final class DefaultStatementClassifierTest {
    private final DefaultStatementClassifier classifier = new DefaultStatementClassifier();

    @Test
    void test_AC3405_2_selectAndWithSelectAreTheOnlyAcceptedClasses() {
        Assertions.assertEquals(StatementClassification.SELECT, classifier.classify("SELECT 'semi;colon', value FROM t"));
        Assertions.assertEquals(StatementClassification.WITH_SELECT,
                classifier.classify("WITH a AS (SELECT 1), b(x) AS (WITH c AS (SELECT 2) SELECT * FROM c) " +
                        "SELECT * FROM a"));
    }

    @Test
    void test_AC3405_2_malformedQuotedAndParenthesizedInputFailsClosed() {
        Assertions.assertThrows(StatementRejectedException.class, () -> classifier.classify("SELECT 'unterminated"));
        Assertions.assertThrows(StatementRejectedException.class, () -> classifier.classify("SELECT (1"));
        Assertions.assertThrows(StatementRejectedException.class,
                () -> classifier.classify("WITH x AS (SELECT 1 SELECT * FROM x"));
        Assertions.assertThrows(StatementRejectedException.class,
                () -> classifier.classify("WITH x AS (DELETE FROM t) SELECT * FROM x"));
    }

    @Test
    void test_AC3405_2_quotedKeywordsDoNotChangeClassification() {
        Assertions.assertEquals(StatementClassification.SELECT,
                classifier.classify("SELECT 'DELETE', \"SHOW\", `CALL` FROM t"));
        Assertions.assertThrows(StatementRejectedException.class, () -> classifier.classify("-- SELECT 1\nSELECT 1"));
        Assertions.assertThrows(StatementRejectedException.class, () -> classifier.classify("/* SELECT */ SELECT 1"));
    }
}
