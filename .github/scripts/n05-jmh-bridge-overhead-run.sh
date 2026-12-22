#!/usr/bin/env bash
# P09-E3078 N05 -- real hosted execution of the JMH bridge-overhead harness on
# spikes/P053-E3078/fixtures/n05-jmh-bridge-overhead. Per the merged Plan's N05 section and
# EA-EAP-Appbase's 2026-12-21T23:18:00Z corrective ruling: a committed JMH harness with the
# exact frozen protocol (5 warmup iterations, 3 forks, 10 measurement iterations, Throughput and
# SampleTime modes, GC allocation profiling, 1 and 32 concurrent logical consumers) is
# already-approved N05 scope, not optional.
#
# Usage: n05-jmh-bridge-overhead-run.sh <evidence-output-dir>
set -euo pipefail

: "${JAVA_HOME:?JAVA_HOME must point at the pinned JDK 25}"

out="${1:?usage: n05-jmh-bridge-overhead-run.sh <evidence-output-dir>}"
repo_root="$(git rev-parse --show-toplevel)"
fixture="$repo_root/spikes/P053-E3078/fixtures/n05-jmh-bridge-overhead"
work="${RUNNER_TEMP:-/tmp}/n05-jmh-bridge-overhead-work"
mkdir -p "$out" "$work"

# --- Provision Maven 3.9.11 directly, checksum-verified (same pin as every other N0x job). ---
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

# --- Real environment evidence, captured once, alongside the raw results -- not invented after
# the fact and not echoed from pom.xml properties alone. Per EA-EAP-Appbase's
# 2026-12-21T23:50:00Z review: nproc + uname -a alone is not the Plan's CPU/OS metadata, and an
# ephemeral hosted runner's CPU must not be called "pinned" -- it is disclosed below as captured
# runner metadata, not a dedicated, permanently fixed benchmark host. ---
mkdir -p "$out/jmh"
{
  echo "=== N05 captured environment evidence (hosted CI runner, not a dedicated benchmark host) ==="
  echo "--- jdk ---"
  "$JAVA_HOME/bin/java" -version 2>&1
  echo "--- maven ---"
  "$MVN" -version
  echo "--- os-release ---"
  cat /etc/os-release 2>/dev/null || echo "WARNING: /etc/os-release not present on this runner"
  echo "--- uname -a ---"
  uname -a
  echo "--- lscpu (CPU model/topology) ---"
  lscpu 2>/dev/null || echo "WARNING: lscpu not available on this runner"
  echo "--- logical_cpus (nproc) ---"
  nproc
} | tee "$out/jmh/metadata.txt"

# --- Resolved Kotlin/coroutines/Reactor/JMH versions, from the fixture's own real
# `mvn dependency:tree` -- what Maven actually resolved, not just what pom.xml requested (the
# same "verify, don't assume" discipline the N03 README correction used). ---
dependency_tree="$out/jmh/dependency-tree.txt"
dep_tree_status=0
"$MVN" -B -ntp -f "$fixture/pom.xml" dependency:tree | tee "$dependency_tree" || dep_tree_status=$?
if [[ "$dep_tree_status" -ne 0 ]]; then
  echo "FAIL" | tee "$out/jmh/build-result.txt"
  echo "n05-jmh-bridge-overhead-run.sh: dependency:tree failed (exit $dep_tree_status) -- partial metadata.txt/dependency-tree.txt preserved above, same transient-dependency-resolution genre N03 hit" >&2
  exit "$dep_tree_status"
fi
# --- Fail closed, per EA-EAP-Appbase's 2026-12-22T00:18:00Z review: a WARNING that silently
# lets the build go green with incomplete resolved-dependency metadata is not acceptable. Each
# of the 5 expected coordinates is checked individually, at its exact pinned version (per the
# 2026-12-22T00:24:00Z follow-up: any digit-leading version was previously accepted instead of
# the fixture's own pinned versions, confirmed directly against pom.xml's kotlin.version/
# coroutines.version/reactor.version/jmh.version properties, and kotlinx-coroutines-reactor was
# missing from this check entirely), so a genuinely missing or mismatched one fails this job, not
# just prints a warning next to an otherwise-PASS build. ---
resolved_deps_status=0
resolved_deps_summary="$out/jmh/metadata.txt"
{
  echo "=== N05 resolved dependency versions (grepped from the real dependency:tree above) ==="
} | tee -a "$resolved_deps_summary"
for coordinate_version in \
  'org\.jetbrains\.kotlin:kotlin-stdlib:jar:2\.5\.0:' \
  'org\.jetbrains\.kotlinx:kotlinx-coroutines-core:jar:1\.11\.0:' \
  'org\.jetbrains\.kotlinx:kotlinx-coroutines-reactor:jar:1\.11\.0:' \
  'io\.projectreactor:reactor-core:jar:3\.6\.8:' \
  'org\.openjdk\.jmh:jmh-core:jar:1\.37:'
do
  line="$(grep -E "$coordinate_version" "$dependency_tree" || true)"
  if [[ -z "$line" ]]; then
    echo "FATAL: expected dependency coordinate+version matching /$coordinate_version/ not found in dependency:tree output" | tee -a "$resolved_deps_summary" >&2
    resolved_deps_status=1
  else
    echo "$line" | tee -a "$resolved_deps_summary"
  fi
done
if [[ "$resolved_deps_status" -ne 0 ]]; then
  echo "FAIL" | tee "$out/jmh/build-result.txt"
  echo "n05-jmh-bridge-overhead-run.sh: one or more expected resolved dependencies missing -- failing closed, not reporting an incomplete-metadata build as a pass" >&2
  exit 1
fi

# --- Build the shaded, executable benchmark jar. ---
jmh_build_status=0
"$MVN" -B -ntp -f "$fixture/pom.xml" package 2>&1 | tee "$out/jmh/build.txt" || jmh_build_status=$?
if [[ "$jmh_build_status" -ne 0 ]]; then
  echo "FAIL" | tee "$out/jmh/build-result.txt"
  echo "n05-jmh-bridge-overhead-run.sh: package failed, exit $jmh_build_status" >&2
  exit "$jmh_build_status"
fi
echo "PASS" | tee "$out/jmh/build-result.txt"

benchmarks_jar="$fixture/target/benchmarks.jar"
if [[ ! -f "$benchmarks_jar" ]]; then
  echo "FATAL: $benchmarks_jar was not produced by the shade plugin" >&2
  exit 1
fi

# --- Run the frozen protocol: 1 and 32 logical consumers, each its own full invocation (both
# Throughput and SampleTime run per invocation via the class-level @BenchmarkMode), 5 warmup / 3
# forks / 10 measurement iterations, 1s per iteration (a disclosed choice for the Plan's
# unspecified iteration duration, not a substitution for any specified count), GC allocation
# profiling, raw JSON output with confidence/error bars. -foe (fail-on-error) makes a thrown
# exception inside any arm a real run failure, not a silently-skipped row. ---
run_jmh() {
  local threads="$1"
  local json_out="$out/jmh/results-threads${threads}.json"
  local log_out="$out/jmh/console-threads${threads}.txt"
  local status=0
  "$JAVA_HOME/bin/java" -jar "$benchmarks_jar" \
    -wi 5 -i 10 -f 3 -w 1s -r 1s -t "$threads" \
    -prof gc -rf json -rff "$json_out" -foe true \
    2>&1 | tee "$log_out" || status=$?
  return "$status"
}

threads1_status=0
run_jmh 1 || threads1_status=$?
threads32_status=0
run_jmh 32 || threads32_status=$?

overall_status=0
if [[ "$threads1_status" -ne 0 || "$threads32_status" -ne 0 ]]; then
  overall_status=1
fi

if [[ "$overall_status" -eq 0 ]]; then
  echo PASS | tee "$out/jmh/run-result.txt"
else
  echo FAIL | tee "$out/jmh/run-result.txt"
  echo "n05-jmh-bridge-overhead-run.sh: threads=1 exit $threads1_status, threads=32 exit $threads32_status" >&2
fi

echo "n05-jmh-bridge-overhead-run.sh: real JMH execution against the fixed-payload fixture, evidence under $out"
exit "$overall_status"
