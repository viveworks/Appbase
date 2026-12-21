#!/usr/bin/env bash
# P053-E3078 N01/N02 -- real hosted execution of the N01 baseline fixtures (Maven + Gradle
# compile, capturing real friction-finding evidence) and the N02 coroutine-bridge probes (real
# JUnit 5 test execution), per EA-Super's ruling that PR#67 stays held until real hosted N01 and
# N02 execution evidence lands green (relayed by EA-EAP-Appbase, 2026-12-21T18:53:25Z). Neither
# fixture has ever had a hosted job point a real Maven/Gradle invocation directly at it before --
# this closes that gap for both, the same way n03-compat-matrix-run.sh already did for N03.
#
# Scope: touches only spikes/P053-E3078/fixtures/maven-baseline/**,
# spikes/P053-E3078/fixtures/gradle-kotlin-dsl/**, and
# spikes/P053-E3078/fixtures/n02-coroutine-probes/**, plus the same 4 named real Appbase
# artifacts N03's job already installs locally (never published). Creates no production Kotlin
# module. Does not touch N03's own fixtures or evidence.
#
# Maven and Gradle are provisioned by the same direct checksum-verified download N03 already
# uses, for the same reason: the frozen version this prints is the version that actually ran, not
# an assumption about the runner image. N01 pins no Maven/Gradle version of its own beyond
# Gradle 9.1.0 (FREEZE.md Freeze 2); reusing N03's already-verified 3.9.11/9.1.0 pair here avoids
# introducing a second, unpinned build-tool version into this spike.
#
# Usage: n01-n02-real-evidence-run.sh <evidence-output-dir>
set -euo pipefail

: "${JAVA_HOME:?JAVA_HOME must point at the pinned JDK 25}"

out="${1:?usage: n01-n02-real-evidence-run.sh <evidence-output-dir>}"
repo_root="$(git rev-parse --show-toplevel)"
fixtures="$repo_root/spikes/P053-E3078/fixtures"
work="${RUNNER_TEMP:-/tmp}/n01-n02-real-evidence-work"
mkdir -p "$out" "$work"

# --- Provision Maven 3.9.11 directly, checksum-verified (same pin as n03-compat-matrix-run.sh). ---
maven_home="$work/apache-maven-3.9.11"
if [[ ! -x "$maven_home/bin/mvn" ]]; then
  maven_tgz="$work/apache-maven-3.9.11-bin.tar.gz"
  curl -fsSL -o "$maven_tgz" "https://archive.apache.org/dist/maven/maven-3/3.9.11/binaries/apache-maven-3.9.11-bin.tar.gz"
  echo "bcfe4fe305c962ace56ac7b5fc7a08b87d5abd8b7e89027ab251069faebee516b0ded8961445d6d91ec1985dfe30f8153268843c89aa392733d1a3ec956c9978  $maven_tgz" | sha512sum -c -
  tar -xzf "$maven_tgz" -C "$work"
fi
MVN="$maven_home/bin/mvn"
"$MVN" -version | tee "$out/maven-version.txt"
grep -q '^Apache Maven 3\.9\.11' "$out/maven-version.txt" || { echo "FATAL: provisioned mvn is not 3.9.11" >&2; exit 1; }

# --- Provision Gradle 9.1.0 directly, checksum-verified (matches gradle-kotlin-dsl's own
# gradle-wrapper.properties pin, FREEZE.md Freeze 2). ---
gradle_home="$work/gradle-9.1.0"
if [[ ! -x "$gradle_home/bin/gradle" ]]; then
  gradle_zip="$work/gradle-9.1.0-bin.zip"
  curl -fsSL -o "$gradle_zip" "https://services.gradle.org/distributions/gradle-9.1.0-bin.zip"
  echo "a17ddd85a26b6a7f5ddb71ff8b05fc5104c0202c6e64782429790c933686c806  $gradle_zip" | sha256sum -c -
  unzip -q "$gradle_zip" -d "$work"
fi
GRADLE="$gradle_home/bin/gradle"
"$GRADLE" --version | tee "$out/gradle-version.txt"
grep -q '^Gradle 9\.1\.0' "$out/gradle-version.txt" || { echo "FATAL: provisioned gradle is not 9.1.0" >&2; exit 1; }

# --- Install the 4 named prerequisite Appbase artifacts locally -- never published, same
# mechanism and same 4 coordinates n03-compat-matrix-run.sh already installs. ---
"$MVN" -B -ntp -P quick-profile \
  -pl com.viveworks.appbase:appbase-client-r2dbc,com.viveworks.appbase:appbase-client-redis,com.viveworks.appbase:appbase-client-zookeeper,com.viveworks.appbase:appbase-bootstrap-reactor-netty \
  -am -DskipTests clean install \
  | tee "$out/prerequisite-install.log"

# --- N01: Maven baseline fixture. Real compile (not syntax-only parsing); friction findings
# (FRICTION-LEDGER.md F001/F002) are expected to surface as compiler warnings, not failures. ---
n01_maven_out="$out/n01-maven"
mkdir -p "$n01_maven_out"
echo "=== N01 maven-baseline: clean compile ===" | tee "$n01_maven_out/compile-result.txt"
if "$MVN" -B -ntp -f "$fixtures/maven-baseline/pom.xml" clean compile 2>&1 | tee -a "$n01_maven_out/compile-result.txt"; then
  echo PASS | tee -a "$n01_maven_out/compile-result.txt"
else
  echo FAIL | tee -a "$n01_maven_out/compile-result.txt"
  exit 1
fi

# --- N01: Gradle Kotlin-DSL sibling. Invoked with the provisioned Gradle binary directly (same
# pattern n03-compat-matrix-run.sh's own gradle rows already use) rather than generating wrapper
# files into the checkout -- the pin this job actually runs is the provisioned, checksum-verified
# $GRADLE, identical either way. ---
n01_gradle_out="$out/n01-gradle"
mkdir -p "$n01_gradle_out"
echo "=== N01 gradle-kotlin-dsl: compileKotlin ===" | tee "$n01_gradle_out/compile-result.txt"
if "$GRADLE" --project-dir "$fixtures/gradle-kotlin-dsl" --console=plain compileKotlin 2>&1 | tee -a "$n01_gradle_out/compile-result.txt"; then
  echo PASS | tee -a "$n01_gradle_out/compile-result.txt"
else
  echo FAIL | tee -a "$n01_gradle_out/compile-result.txt"
  exit 1
fi

# --- N02: coroutine-bridge probes. Real JUnit 5 execution (surefire skipTests removed, plugin
# version pinned, see the pom.xml change in this same commit) -- this is the one place these
# probes have ever actually run; pass/fail counts come only from the real surefire output below,
# nothing is assumed or fabricated. ---
n02_out="$out/n02"
mkdir -p "$n02_out"
echo "=== N02 n02-coroutine-probes: test ===" | tee "$n02_out/test-result.txt"
if "$MVN" -B -ntp -f "$fixtures/n02-coroutine-probes/pom.xml" test 2>&1 | tee -a "$n02_out/test-result.txt"; then
  echo PASS | tee -a "$n02_out/test-result.txt"
else
  echo FAIL | tee -a "$n02_out/test-result.txt"
  exit 1
fi
surefire_dir="$fixtures/n02-coroutine-probes/target/surefire-reports"
if [[ -d "$surefire_dir" ]]; then
  mkdir -p "$n02_out/surefire-reports"
  cp "$surefire_dir"/*.txt "$surefire_dir"/*.xml "$n02_out/surefire-reports/" 2>/dev/null || true
fi

echo "n01-n02-real-evidence-run.sh: N01 (Maven + Gradle compile) and N02 (real test run) both executed, evidence under $out"
