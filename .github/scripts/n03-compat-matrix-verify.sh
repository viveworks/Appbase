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

for f in source-identity.txt abi-diff-maven-min-vs-current.txt abi-diff-gradle-min-vs-current.txt \
         jdeps-maven-min-classes-on-current-classpath.txt jdeps-maven-current-classes-on-min-classpath.txt; do
  [[ -s "$evidence/$f" ]] || missing+=("$f (missing or empty)")
done

if [[ ${#missing[@]} -gt 0 ]]; then
  echo "FATAL: N03 evidence incomplete, refusing to report this job as a pass:" >&2
  printf '  - %s\n' "${missing[@]}" >&2
  exit 1
fi

echo "N03 evidence complete: all 4 rows + cross-row diffs present and non-empty."
