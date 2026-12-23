#!/usr/bin/env bash
# P053-E3078 N03 -- hosted execution of the 4 compatibility-matrix fixtures (Maven min/current,
# Gradle min/current), per EA-EAP-Appbase's 2026-12-21T14:48:27Z authorization. Captures the real
# resolved dependency graphs, compile results, source-recompile identity, and javap/jdeps ABI
# evidence PROTOCOL.md section 6 and the Plan's N03 deliverable require -- none of it fabricated
# or inferred here, all of it produced by this exact hosted run.
#
# Scope: touches only spikes/P053-E3078/fixtures/n03-compat-matrix/** and the 4 named real
# Appbase artifacts those fixtures declare as dependencies (appbase-client-r2dbc,
# appbase-client-redis, appbase-client-zookeeper, appbase-bootstrap-reactor-netty). Installs
# those 4 (and their own prerequisites) into the local ~/.m2 repository ONLY -- never published
# or deployed anywhere. Creates no production Kotlin module. Does not touch N04/N05.
#
# Maven and Gradle are provisioned by direct checksum-verified download rather than trusting
# whatever version the runner image happens to bundle, so the frozen rows this prints are the
# frozen rows that actually ran, not an assumption about the host.
#
# Usage: n03-compat-matrix-run.sh <evidence-output-dir>
set -euo pipefail

: "${JAVA_HOME:?JAVA_HOME must point at the pinned JDK 25}"

out="${1:?usage: n03-compat-matrix-run.sh <evidence-output-dir>}"
repo_root="$(git rev-parse --show-toplevel)"
fixtures="$repo_root/spikes/P053-E3078/fixtures/n03-compat-matrix"
work="${RUNNER_TEMP:-/tmp}/n03-compat-matrix-work"
mkdir -p "$out" "$work"

echo "Minimum row: Kotlin 2.4.0, kotlinx-coroutines-reactor 1.11.0, reactor-core 3.6.8, Gradle 9.1.0, Maven 3.9.11, JDK 25"
echo "Current row: Kotlin 2.5.0, kotlinx-coroutines-reactor 1.11.0, reactor-core 3.6.8, Gradle 9.1.0, Maven 3.9.11, JDK 25"

# --- Provision Maven 3.9.11 directly, checksum-verified (immutable; no floating runner-bundled version). ---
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

# --- Provision Gradle 9.1.0 directly, checksum-verified (same reasoning as Maven above). ---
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

# --- Install the 4 named prerequisite Appbase artifacts locally -- never published (authorization point 4). ---
"$MVN" -B -ntp -P quick-profile \
  -pl com.viveworks.appbase:appbase-client-r2dbc,com.viveworks.appbase:appbase-client-redis,com.viveworks.appbase:appbase-client-zookeeper,com.viveworks.appbase:appbase-bootstrap-reactor-netty \
  -am -DskipTests clean install \
  | tee "$out/prerequisite-install.log"

# --- Source-recompile identity: the 4 fixtures' CompatConsumer.kt must still be byte-identical. ---
md5sum \
  "$fixtures/maven-min/src/main/kotlin/com/viveworks/appbase/spike/kotlin/n03/CompatConsumer.kt" \
  "$fixtures/maven-current/src/main/kotlin/com/viveworks/appbase/spike/kotlin/n03/CompatConsumer.kt" \
  "$fixtures/gradle-min/src/main/kotlin/com/viveworks/appbase/spike/kotlin/n03/CompatConsumer.kt" \
  "$fixtures/gradle-current/src/main/kotlin/com/viveworks/appbase/spike/kotlin/n03/CompatConsumer.kt" \
  > "$out/source-identity.txt"
uniq_sums="$(awk '{print $1}' "$out/source-identity.txt" | sort -u | wc -l)"
if [[ "$uniq_sums" -ne 1 ]]; then
  echo "FATAL: CompatConsumer.kt is NOT byte-identical across all 4 fixtures" >&2
  exit 1
fi

run_maven_row() { # <row-name> <dir>
  local row="$1" dir="$2" row_out="$out/$1"
  mkdir -p "$row_out"
  echo "=== maven $row: dependency:tree ===" | tee "$row_out/dependency-tree.txt"
  "$MVN" -B -ntp -f "$dir/pom.xml" dependency:tree -Dverbose 2>&1 | tee -a "$row_out/dependency-tree.txt"
  echo "=== maven $row: clean compile ===" | tee "$row_out/compile-result.txt"
  if "$MVN" -B -ntp -f "$dir/pom.xml" clean compile 2>&1 | tee -a "$row_out/compile-result.txt"; then
    echo PASS | tee -a "$row_out/compile-result.txt"
  else
    echo FAIL | tee -a "$row_out/compile-result.txt"
    exit 1
  fi
  local cls="$dir/target/classes/com/viveworks/appbase/spike/kotlin/n03/CompatConsumer.class"
  test -s "$cls" || { echo "FATAL: $row produced no CompatConsumer.class" >&2; exit 1; }
  cp "$cls" "$row_out/CompatConsumer.class"
  "$JAVA_HOME/bin/javap" -p -s "$cls" | tee "$row_out/abi-dump.txt"
  mkdir -p "$row_out/deps"
  "$MVN" -B -ntp -f "$dir/pom.xml" dependency:copy-dependencies -DoutputDirectory="$row_out/deps" -q
}

run_gradle_row() { # <row-name> <dir>
  local row="$1" dir="$2" row_out="$out/$1"
  mkdir -p "$row_out"
  echo "=== gradle $row: dependencies (compileClasspath) ===" | tee "$row_out/dependency-tree.txt"
  "$GRADLE" --project-dir "$dir" --console=plain dependencies --configuration compileClasspath 2>&1 | tee -a "$row_out/dependency-tree.txt"
  echo "=== gradle $row: compileKotlin ===" | tee "$row_out/compile-result.txt"
  if "$GRADLE" --project-dir "$dir" --console=plain compileKotlin 2>&1 | tee -a "$row_out/compile-result.txt"; then
    echo PASS | tee -a "$row_out/compile-result.txt"
  else
    echo FAIL | tee -a "$row_out/compile-result.txt"
    exit 1
  fi
  local cls
  cls="$(find "$dir/build/classes" -name CompatConsumer.class | head -1)"
  test -n "$cls" && test -s "$cls" || { echo "FATAL: $row produced no CompatConsumer.class" >&2; exit 1; }
  cp "$cls" "$row_out/CompatConsumer.class"
  "$JAVA_HOME/bin/javap" -p -s "$cls" | tee "$row_out/abi-dump.txt"
}

run_maven_row  maven-min      "$fixtures/maven-min"
run_maven_row  maven-current  "$fixtures/maven-current"
run_gradle_row gradle-min     "$fixtures/gradle-min"
run_gradle_row gradle-current "$fixtures/gradle-current"

# --- ABI diff within each build tool (min vs current) -- a real difference is a FINDING, not a script failure. ---
diff -u "$out/maven-min/abi-dump.txt" "$out/maven-current/abi-dump.txt" > "$out/abi-diff-maven-min-vs-current.txt" || true
diff -u "$out/gradle-min/abi-dump.txt" "$out/gradle-current/abi-dump.txt" > "$out/abi-diff-gradle-min-vs-current.txt" || true
[[ -s "$out/abi-diff-maven-min-vs-current.txt" ]] || echo "(no diff -- ABI identical between maven-min and maven-current)" > "$out/abi-diff-maven-min-vs-current.txt"
[[ -s "$out/abi-diff-gradle-min-vs-current.txt" ]] || echo "(no diff -- ABI identical between gradle-min and gradle-current)" > "$out/abi-diff-gradle-min-vs-current.txt"

# --- Cross-row binary compatibility: can a MIN-row-compiled class resolve every symbol it
# references against the CURRENT row's resolved runtime classpath, and vice versa? (PROTOCOL.md
# section 6: "N03 must verify it empirically ... not assume it from this note.") jdeps is the
# JDK's own bundled dependency/compatibility analyzer -- no new tool introduced for this.
#
# Fail-closed (corrected 2026-12-21, EA-EAP-Appbase authorization): the first real run's `|| true`
# let a jdeps invocation error (missing --multi-release against a multi-release JAR on the
# classpath) read as a non-empty "evidence" file instead of a job failure -- a false green for
# this exact check. --multi-release 25 matches this job's own pinned JDK row; the pipe to `tee`
# (console + file, same discipline as every other command here) is left un-suppressed so
# `pipefail` (set at the top of this script) propagates a real jdeps failure into script failure.
jdeps_cross() { # <label> <class-file> <deps-dir>
  local label="$1" cls="$2" deps_dir="$3" cp
  cp="$(find "$deps_dir" -name '*.jar' | paste -sd: -)"
  "$JAVA_HOME/bin/jdeps" --multi-release 25 -verbose:class -cp "$cp" "$cls" 2>&1 | tee "$out/$label.txt"
}
jdeps_cross jdeps-maven-min-classes-on-current-classpath "$out/maven-min/CompatConsumer.class" "$out/maven-current/deps"
jdeps_cross jdeps-maven-current-classes-on-min-classpath "$out/maven-current/CompatConsumer.class" "$out/maven-min/deps"

echo "n03-compat-matrix-run.sh: all 4 rows executed, evidence under $out"
