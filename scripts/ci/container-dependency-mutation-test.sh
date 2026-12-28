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
# Proves the appbase-client-cloud-serverless-runtime `ban-container-dependencies` enforcer rule
# (searchTransitive=true, P02-E03/N01) actually fails the build when a representative servlet or
# reactor-netty coordinate is reintroduced, not merely that it passes on today's clean graph. A
# green `mvn validate` on the unmutated pom proves nothing about whether the rule would catch a
# regression; this mutates the module's own pom.xml, runs the real enforcer, and asserts it fails,
# then restores the pom unconditionally.

set -euo pipefail

readonly MODULE="appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-serverless-runtime"
readonly MODULE_POM="${MODULE}/pom.xml"

current_backup=""

restore_pom() {
  if [[ -n "${current_backup}" && -f "${current_backup}" ]]; then
    cp "${current_backup}" "${MODULE_POM}"
    rm -f "${current_backup}"
  fi
  current_backup=""
}

trap restore_pom EXIT

run_enforcer() {
  mvn -B -ntp -pl "${MODULE}" validate
}

apply_mutant() {
  local mutant="$1"
  python3 - "${mutant}" "${MODULE_POM}" <<'PY'
import pathlib
import sys

mutant, pom_name = sys.argv[1:]
pom = pathlib.Path(pom_name)
text = pom.read_text(encoding="utf-8")
anchor = "    </dependencies>"
mutations = {
    "servlet-api": (
        "        <dependency>\n"
        "            <groupId>jakarta.servlet</groupId>\n"
        "            <artifactId>jakarta.servlet-api</artifactId>\n"
        "        </dependency>\n"
    ),
    "reactor-netty-http": (
        "        <dependency>\n"
        "            <groupId>io.projectreactor.netty</groupId>\n"
        "            <artifactId>reactor-netty-http</artifactId>\n"
        "        </dependency>\n"
    ),
}
inserted = mutations[mutant]
if text.count(anchor) != 1:
    raise SystemExit(f"{mutant}: expected one </dependencies> anchor, found {text.count(anchor)}")
pom.write_text(text.replace(anchor, inserted + anchor), encoding="utf-8")
PY
}

run_mutant() {
  local mutant="$1"
  current_backup="$(mktemp)"
  cp "${MODULE_POM}" "${current_backup}"
  apply_mutant "${mutant}"

  set +e
  run_enforcer
  local status=$?
  set -e
  restore_pom

  if [[ ${status} -eq 0 ]]; then
    echo "SURVIVED: ${mutant}" >&2
    return 1
  fi
  echo "KILLED: ${mutant}"
}

# Sanity baseline: the real, unmutated pom must still pass the rule before any mutant is applied.
run_enforcer

run_mutant servlet-api
run_mutant reactor-netty-http

echo "Mutation receipt: 2/2 container-dependency mutants killed"
