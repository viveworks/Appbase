#!/usr/bin/env bash
# P09-E3078 N04 -- real hosted execution of the coroutine showcase on
# examples/tasks-quickstart-reactor-netty (per EA-EAP-Appbase's 2026-12-21T21:41:00Z ruling: host
# builds are prohibited and this AC promises a runnable deterministic example, so source/manual
# commands alone are not sufficient evidence -- the same gap class N01/N02 had before
# n01-n02-real-evidence-run.sh existed).
#
# Scope: touches only examples/tasks-quickstart-reactor-netty/**. Unlike N01-N03's spike
# fixtures, this module depends on the *published* com.viveworks.appbase 1.0.0 coordinates
# (resolved from real Maven Central via its own pom.xml's dependencyManagement import), not the
# in-repo 2.0.0-SNAPSHOT reactor -- no local prerequisite `mvn install` of any Appbase module is
# needed or performed here.
#
# Usage: n04-coroutine-showcase-run.sh <evidence-output-dir>
set -euo pipefail

: "${JAVA_HOME:?JAVA_HOME must point at the pinned JDK 25}"

out="${1:?usage: n04-coroutine-showcase-run.sh <evidence-output-dir>}"
repo_root="$(git rev-parse --show-toplevel)"
example="$repo_root/examples/tasks-quickstart-reactor-netty"
work="${RUNNER_TEMP:-/tmp}/n04-coroutine-showcase-work"
mkdir -p "$out" "$work"

# --- Provision Maven 3.9.11 directly, checksum-verified (same pin as n01-n02/n03's own jobs). ---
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

# --- The coroutine showcase: a clean-checkout `mvn test` against this example's own pom.xml,
# resolving the real published com.viveworks.appbase 1.0.0 coordinates plus test-scoped
# kotlin-stdlib/kotlinx-coroutines-reactor from real Maven Central. This is the first time any
# hosted job has pointed a real Maven invocation at this example at all. ---
mkdir -p "$out/showcase"
echo "=== N04 tasks-quickstart-reactor-netty: test ===" | tee "$out/showcase/test-result.txt"
# Capture the real mvn exit status without aborting here (the `||` exempts this pipeline from
# set -e) -- partial surefire XML from a genuinely failing run must still be copied below and
# reach the always() verifier/uploader, not be lost to an immediate exit before the copy ever
# runs.
test_status=0
"$MVN" -B -ntp -f "$example/pom.xml" test 2>&1 | tee -a "$out/showcase/test-result.txt" || test_status=$?
if [[ "$test_status" -eq 0 ]]; then
  echo PASS | tee -a "$out/showcase/test-result.txt"
else
  echo FAIL | tee -a "$out/showcase/test-result.txt"
fi

surefire_dir="$example/target/surefire-reports"
if [[ -d "$surefire_dir" ]]; then
  mkdir -p "$out/showcase/surefire-reports"
  cp "$surefire_dir"/*.txt "$surefire_dir"/*.xml "$out/showcase/surefire-reports/" 2>/dev/null || true
fi

echo "n04-coroutine-showcase-run.sh: real mvn test executed against the published-artifact example, evidence under $out"
exit "$test_status"
