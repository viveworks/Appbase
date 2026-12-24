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
#
# P01-E03 N05 (#3357) equivalent, one layer down, of ai-provider-mapping-mutation-test.sh: proves
# each Cloud ChatModel leaf's own content/usage/error-code mapping is actually exercised by its
# own fixture test, not just compiled.

set -euo pipefail

readonly BEDROCK_MODULE="appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-aws/appbase-client-cloud-aws-bedrock"
readonly VERTEXAI_MODULE="appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-gcp/appbase-client-cloud-gcp-vertexai"
readonly AZURE_MODULE="appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-azure/appbase-client-cloud-azure-openai"

readonly BEDROCK_SOURCE_DIR="${BEDROCK_MODULE}/src/main/java/com/viveworks/appbase/client/cloud/aws/bedrock"
readonly BEDROCK_SOURCE="${BEDROCK_SOURCE_DIR}/BedrockChatModel.java"
readonly BEDROCK_WIRE_MAPPER_SOURCE="${BEDROCK_SOURCE_DIR}/BedrockWireMapper.java"

readonly VERTEXAI_SOURCE_DIR="${VERTEXAI_MODULE}/src/main/java/com/viveworks/appbase/client/cloud/gcp/vertexai"
readonly VERTEXAI_SOURCE="${VERTEXAI_SOURCE_DIR}/VertexAiChatModel.java"
readonly VERTEXAI_WIRE_MAPPER_SOURCE="${VERTEXAI_SOURCE_DIR}/VertexAiWireMapper.java"

readonly AZURE_SOURCE_DIR="${AZURE_MODULE}/src/main/java/com/viveworks/appbase/client/cloud/azure/openai"
readonly AZURE_SOURCE="${AZURE_SOURCE_DIR}/AzureOpenAiChatModel.java"
readonly AZURE_WIRE_MAPPER_SOURCE="${AZURE_SOURCE_DIR}/AzureOpenAiWireMapper.java"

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
    "bedrock-chunk-content": (
        "new ChatMessage(ChatRole.ASSISTANT, text, Map.of()), finishReason, usage, Map.of());",
        'new ChatMessage(ChatRole.ASSISTANT, "", Map.of()), finishReason, usage, Map.of());',
    ),
    "bedrock-token-usage": (
        "return new TokenUsage(usage.inputTokens(), usage.outputTokens());",
        "return new TokenUsage(usage.outputTokens(), usage.inputTokens());",
    ),
    "bedrock-authorization-error": (
        "case HTTP_FORBIDDEN -> ChatErrorCode.AUTHORIZATION;",
        "case HTTP_FORBIDDEN -> ChatErrorCode.AUTHENTICATION;",
    ),
    "vertexai-chunk-content": (
        "new ChatMessage(ChatRole.ASSISTANT, text, Map.of()), finishReason.get(), usage, Map.of());",
        'new ChatMessage(ChatRole.ASSISTANT, "", Map.of()), finishReason.get(), usage, Map.of());',
    ),
    "vertexai-token-usage": (
        "usage.candidatesTokenCount().map(candidates -> new TokenUsage(prompt, candidates))))",
        "usage.candidatesTokenCount().map(candidates -> new TokenUsage(candidates, prompt))))",
    ),
    "vertexai-authorization-error": (
        "case HTTP_FORBIDDEN -> ChatErrorCode.AUTHORIZATION;",
        "case HTTP_FORBIDDEN -> ChatErrorCode.AUTHENTICATION;",
    ),
    "azure-openai-chunk-content": (
        "new ChatMessage(ChatRole.ASSISTANT, text, Map.of()), finishReason.get(), usage, Map.of());",
        'new ChatMessage(ChatRole.ASSISTANT, "", Map.of()), finishReason.get(), usage, Map.of());',
    ),
    "azure-openai-token-usage": (
        "usage.completionTokens().map(completion -> new TokenUsage(prompt, completion))))",
        "usage.completionTokens().map(completion -> new TokenUsage(completion, prompt))))",
    ),
    "azure-openai-authorization-error": (
        "case HTTP_FORBIDDEN -> ChatErrorCode.AUTHORIZATION;",
        "case HTTP_FORBIDDEN -> ChatErrorCode.AUTHENTICATION;",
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

mvn -B -ntp -pl "${BEDROCK_MODULE},${VERTEXAI_MODULE},${AZURE_MODULE}" -am \
  -DskipTests install
run_leaf_test "${BEDROCK_MODULE}" BedrockChatModelTest
run_leaf_test "${VERTEXAI_MODULE}" VertexAiChatModelTest
run_leaf_test "${AZURE_MODULE}" AzureOpenAiChatModelTest

run_mutant bedrock-chunk-content "${BEDROCK_SOURCE}" "${BEDROCK_MODULE}" BedrockChatModelTest
run_mutant bedrock-token-usage \
  "${BEDROCK_WIRE_MAPPER_SOURCE}" "${BEDROCK_MODULE}" BedrockChatModelTest
run_mutant bedrock-authorization-error "${BEDROCK_SOURCE}" "${BEDROCK_MODULE}" BedrockChatModelTest
run_mutant vertexai-chunk-content "${VERTEXAI_SOURCE}" "${VERTEXAI_MODULE}" VertexAiChatModelTest
run_mutant vertexai-token-usage \
  "${VERTEXAI_WIRE_MAPPER_SOURCE}" "${VERTEXAI_MODULE}" VertexAiChatModelTest
run_mutant vertexai-authorization-error "${VERTEXAI_SOURCE}" "${VERTEXAI_MODULE}" VertexAiChatModelTest
run_mutant azure-openai-chunk-content "${AZURE_SOURCE}" "${AZURE_MODULE}" AzureOpenAiChatModelTest
run_mutant azure-openai-token-usage \
  "${AZURE_WIRE_MAPPER_SOURCE}" "${AZURE_MODULE}" AzureOpenAiChatModelTest
run_mutant azure-openai-authorization-error "${AZURE_SOURCE}" "${AZURE_MODULE}" AzureOpenAiChatModelTest

echo "Mutation receipt: 9/9 Cloud provider mapping mutants killed"
