#!/usr/bin/env bash
# Fail-closed completeness check for the N03 compatibility-matrix evidence n03-compat-matrix-run.sh
# produces. A missing or empty expected file must fail the job -- an absent/skipped row must never
# be able to report as a pass (EA-EAP-Appbase's 2026-12-21T14:48:27Z authorization, point 5).
set -euo pipefail

evidence="${1:?usage: n03-compat-matrix-verify.sh <evidence-dir>}"
rows=(maven-min maven-current gradle-min gradle-current)
required=(dependency-tree.txt compile-result.txt abi-dump.txt CompatConsumer.class)
missing=()

for row in "${rows[@]}"; do
  for f in "${required[@]}"; do
    path="$evidence/$row/$f"
    [[ -s "$path" ]] || missing+=("$row/$f (missing or empty)")
  done
  if [[ -s "$evidence/$row/compile-result.txt" ]] && ! grep -qx PASS "$evidence/$row/compile-result.txt"; then
    missing+=("$row/compile-result.txt (no PASS line)")
  fi
done

for f in source-identity.txt abi-diff-maven-min-vs-current.txt abi-diff-gradle-min-vs-current.txt; do
  [[ -s "$evidence/$f" ]] || missing+=("$f (missing or empty)")
done

# jdeps cross-row evidence (corrected 2026-12-21, EA-EAP-Appbase authorization): the first real
# run's check only required the file to be non-empty, so a jdeps invocation that errored out
# immediately (multi-release-jar refusal, no --multi-release set) still "passed" this check --
# a false green for the one thing this check exists to catch. Non-emptiness is necessary but not
# sufficient: reject failed-analysis text explicitly, and require the file to contain at least
# one real class-dependency line (jdeps -verbose:class prints these as "X -> Y" arrows), not just
# the absence of an error string. Both cross-row directions are checked and required separately.
check_jdeps() { # <relative-file>
  local f="$1" path="$evidence/$1"
  if [[ ! -s "$path" ]]; then
    missing+=("$f (missing or empty)")
    return
  fi
  if grep -qiE 'Error:|not found|exception in thread|cannot find|unresolved dependency|no such file' "$path"; then
    missing+=("$f (jdeps reported a failed analysis, not a real result)")
    return
  fi
  grep -q -- '->' "$path" || missing+=("$f (no real class-dependency evidence found)")
}
check_jdeps jdeps-maven-min-classes-on-current-classpath.txt
check_jdeps jdeps-maven-current-classes-on-min-classpath.txt

if [[ ${#missing[@]} -gt 0 ]]; then
  echo "FATAL: N03 evidence incomplete, refusing to report this job as a pass:" >&2
  printf '  - %s\n' "${missing[@]}" >&2
  exit 1
fi

echo "N03 evidence complete: all 4 rows + cross-row diffs present and non-empty."
