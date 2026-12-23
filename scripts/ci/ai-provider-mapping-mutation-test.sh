#!/usr/bin/env bash
# Copyright 2019 The original author or authors of Appbase
#
# This project includes software developed by the author or authors of
# Appbase (https://github.com/viveworks/Appbase).
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

set -euo pipefail

readonly OPENAI_MODULE="appbase-java/appbase-ai/appbase-ai-openai"
readonly ANTHROPIC_MODULE="appbase-java/appbase-ai/appbase-ai-anthropic"
readonly OPENAI_SOURCE_DIR="${OPENAI_MODULE}/src/main/java/com/viveworks/appbase/ai/openai"
readonly OPENAI_SOURCE="${OPENAI_SOURCE_DIR}/OpenAiChatModel.java"
readonly OPENAI_WIRE_MAPPER_SOURCE="${OPENAI_SOURCE_DIR}/OpenAiWireMapper.java"
readonly ANTHROPIC_SOURCE_DIR="${ANTHROPIC_MODULE}/src/main/java/com/viveworks/appbase/ai/anthropic"
readonly ANTHROPIC_SOURCE="${ANTHROPIC_SOURCE_DIR}/AnthropicChatModel.java"

current_source=""
current_backup=""

restore_source() {
  if [[ -n "${current_backup}" && -f "${current_backup}" ]]; then
    cp "${current_backup}" "${current_source}"
    rm -f "${current_backup}"
  fi
  current_source=""
  current_backup=""
}

trap restore_source EXIT

run_leaf_test() {
  local module="$1"
  local test_class="$2"
  mvn -B -ntp -f "${module}/pom.xml" \
    -Dtest="${test_class}" test
}

apply_mutant() {
  local mutant="$1"
  local source="$2"
  python3 - "${mutant}" "${source}" <<'PY'
import pathlib
import sys

mutant, source_name = sys.argv[1:]
source = pathlib.Path(source_name)
text = source.read_text(encoding="utf-8")
mutations = {
    "openai-chunk-content": (
        "sequence.getAndIncrement(), content,",
        'sequence.getAndIncrement(), "",',
    ),
    "openai-token-usage": (
        "return new TokenUsage(input, output);",
        "return new TokenUsage(output, input);",
    ),
    "openai-auth-error": (
        "case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHENTICATION;",
        "case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHORIZATION;",
    ),
    "anthropic-chunk-content": (
        "sequence.getAndIncrement(), text.text(), Optional.empty(), Optional.empty(),",
        'sequence.getAndIncrement(), "", Optional.empty(), Optional.empty(),',
    ),
    "anthropic-token-usage": (
        "new TokenUsage(inputTokens.get(), outputTokens.get())",
        "new TokenUsage(outputTokens.get(), inputTokens.get())",
    ),
    "anthropic-auth-error": (
        "case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHENTICATION;",
        "case HTTP_UNAUTHORIZED -> ChatErrorCode.AUTHORIZATION;",
    ),
}
old, new = mutations[mutant]
if text.count(old) != 1:
    raise SystemExit(f"{mutant}: expected one source target, found {text.count(old)}")
source.write_text(text.replace(old, new), encoding="utf-8")
PY
}

run_mutant() {
  local mutant="$1"
  local source="$2"
  local module="$3"
  local test_class="$4"
  current_source="${source}"
  current_backup="$(mktemp)"
  cp "${source}" "${current_backup}"
  apply_mutant "${mutant}" "${source}"

  set +e
  run_leaf_test "${module}" "${test_class}"
  local status=$?
  set -e
  restore_source

  if [[ ${status} -eq 0 ]]; then
    echo "SURVIVED: ${mutant}" >&2
    return 1
  fi
  echo "KILLED: ${mutant}"
}

mvn -B -ntp -pl "${OPENAI_MODULE},${ANTHROPIC_MODULE}" -am \
  -DskipTests install
run_leaf_test "${OPENAI_MODULE}" OpenAiSdkHttpStubTest
run_leaf_test "${ANTHROPIC_MODULE}" AnthropicSdkHttpStubTest

run_mutant openai-chunk-content "${OPENAI_SOURCE}" "${OPENAI_MODULE}" OpenAiSdkHttpStubTest
run_mutant openai-token-usage \
  "${OPENAI_WIRE_MAPPER_SOURCE}" "${OPENAI_MODULE}" OpenAiSdkHttpStubTest
run_mutant openai-auth-error "${OPENAI_SOURCE}" "${OPENAI_MODULE}" OpenAiSdkHttpStubTest
run_mutant anthropic-chunk-content \
  "${ANTHROPIC_SOURCE}" "${ANTHROPIC_MODULE}" AnthropicSdkHttpStubTest
run_mutant anthropic-token-usage \
  "${ANTHROPIC_SOURCE}" "${ANTHROPIC_MODULE}" AnthropicSdkHttpStubTest
run_mutant anthropic-auth-error "${ANTHROPIC_SOURCE}" "${ANTHROPIC_MODULE}" AnthropicSdkHttpStubTest

echo "Mutation receipt: 6/6 provider mapping mutants killed"
