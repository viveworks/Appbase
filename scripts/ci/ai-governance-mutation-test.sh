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

readonly CORE_MODULE="appbase-java/appbase-ai/appbase-ai-core"
readonly BOOTSTRAP_MODULE="appbase-java/appbase-bootstrap/appbase-bootstrap-core"
readonly GOVERNED_SOURCE="${CORE_MODULE}/src/main/java/com/viveworks/appbase/ai/governance/\
GovernedChatModel.java"
readonly TELEMETRY_SOURCE="${BOOTSTRAP_MODULE}/src/main/java/com/viveworks/appbase/bootstrap/core/ai/\
AppbaseChatTelemetry.java"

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

run_test() {
  local module="$1"
  local test_class="$2"
  mvn -B -ntp -f "${module}/pom.xml" -Dtest="${test_class}" test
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
    "request-redaction-bypass": (
        "final ChatRequest safe = redactor.redactRequest(request);",
        "final ChatRequest safe = request;",
    ),
    "response-redaction-bypass": (
        "final ChatResponse safe = redactor.redactResponse(response);",
        "final ChatResponse safe = response;",
    ),
    "stream-redaction-bypass": (
        "safeChunks(streamRedactor.redact(chunk)), 1)",
        "List.of(chunk), 1)",
    ),
    "failure-redaction-bypass": (
        "return safeFailure(failure).flatMap(safe -> Mono.error(safe));",
        "return Mono.error(failure);",
    ),
    "stream-failure-redaction-bypass": (
        "return safeFailure(failure).flatMapMany(safe -> Flux.error(safe));",
        "return Flux.error(failure);",
    ),
    "telemetry-allowlist-bypass": (
        "return allowlist.contains(value) ? value : OTHER_DIMENSION;",
        "return value;",
    ),
    "telemetry-mdc-bypass": (
        "try {\n            MDC.clear();\n            logger.info(LOG_MESSAGE);",
        "try {\n            logger.info(LOG_MESSAGE);",
    ),
}
old, new = mutations[mutant]
count = text.count(old)
if count != 1:
    raise SystemExit(f"{mutant}: expected one source target, found {count}")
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
  run_test "${module}" "${test_class}"
  local status=$?
  set -e
  restore_source

  if [[ ${status} -eq 0 ]]; then
    echo "SURVIVED: ${mutant}" >&2
    return 1
  fi
  echo "KILLED: ${mutant}"
}

run_test "${CORE_MODULE}" "GovernedChatModelTest,GovernedAiFullChainTest"
run_test "${BOOTSTRAP_MODULE}" AppbaseChatTelemetryTest

run_mutant request-redaction-bypass "${GOVERNED_SOURCE}" "${CORE_MODULE}" \
  GovernedAiFullChainTest
run_mutant response-redaction-bypass "${GOVERNED_SOURCE}" "${CORE_MODULE}" \
  GovernedAiFullChainTest
run_mutant stream-redaction-bypass "${GOVERNED_SOURCE}" "${CORE_MODULE}" \
  GovernedAiFullChainTest
run_mutant failure-redaction-bypass "${GOVERNED_SOURCE}" "${CORE_MODULE}" \
  GovernedChatModelTest
run_mutant stream-failure-redaction-bypass "${GOVERNED_SOURCE}" "${CORE_MODULE}" \
  GovernedChatModelTest
run_mutant telemetry-allowlist-bypass "${TELEMETRY_SOURCE}" "${BOOTSTRAP_MODULE}" \
  AppbaseChatTelemetryTest
run_mutant telemetry-mdc-bypass "${TELEMETRY_SOURCE}" "${BOOTSTRAP_MODULE}" \
  AppbaseChatTelemetryTest

echo "Mutation receipt: 7/7 governance boundary mutants killed"
