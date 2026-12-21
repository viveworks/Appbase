#!/usr/bin/env bash
# Fail-closed completeness check for the N01/N02 real-execution evidence
# n01-n02-real-evidence-run.sh produces. Same discipline as n03-compat-matrix-verify.sh: a
# missing/empty file, a compile that did not produce a real PASS, or a test run that reports zero
# tests must all fail this job -- none of them may read as a pass.
set -euo pipefail

evidence="${1:?usage: n01-n02-real-evidence-verify.sh <evidence-dir>}"
missing=()

check_pass() { # <relative-result-file>
  local f="$1" path="$evidence/$1"
  if [[ ! -s "$path" ]]; then
    missing+=("$f (missing or empty)")
    return
  fi
  grep -qx PASS "$path" || missing+=("$f (no PASS line)")
}
check_pass n01-maven/compile-result.txt
check_pass n01-gradle/compile-result.txt
check_pass n02/test-result.txt

# N02's real surefire reports: reject a zero-test run (surefire silently finding no JUnit 5 tests
# would still exit 0 and print PASS above -- this is the fail-closed check for exactly that).
surefire_reports_dir="$evidence/n02/surefire-reports"
if [[ ! -d "$surefire_reports_dir" ]] || ! find "$surefire_reports_dir" -maxdepth 1 -name '*.xml' -print -quit | grep -q .; then
  missing+=("n02/surefire-reports/*.xml (missing -- no real surefire report produced)")
else
  total_tests=0
  total_failures=0
  total_errors=0
  for xml in "$surefire_reports_dir"/*.xml; do
    [[ -f "$xml" ]] || continue
    # The real <testsuite ...> attribute order is not fixed (observed: tests, errors, skipped,
    # failures, flakes) -- extract each attribute independently rather than matching one combined
    # ordered pattern, which would silently never match and (under set -e) abort this script with
    # no diagnostic at all.
    header="$(grep -o '<testsuite [^>]*>' "$xml" | head -1)" || true
    if [[ -z "$header" ]]; then
      missing+=("$(basename "$xml") (no <testsuite ...> element found)")
      continue
    fi
    tests="$(grep -o 'tests="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    failures="$(grep -o 'failures="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    errors="$(grep -o 'errors="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    if [[ -z "$tests" || -z "$failures" || -z "$errors" ]]; then
      missing+=("$(basename "$xml") (tests/failures/errors attribute not found)")
      continue
    fi
    total_tests=$((total_tests + tests))
    total_failures=$((total_failures + failures))
    total_errors=$((total_errors + errors))
  done
  echo "N02 real surefire totals: tests=$total_tests failures=$total_failures errors=$total_errors" | tee "$evidence/n02/surefire-totals.txt"
  if [[ "$total_tests" -eq 0 ]]; then
    missing+=("n02/surefire-reports (reported zero tests -- surefire did not actually run the JUnit 5 probes)")
  fi
  if [[ "$total_failures" -gt 0 || "$total_errors" -gt 0 ]]; then
    missing+=("n02/surefire-reports (tests=$total_tests failures=$total_failures errors=$total_errors -- real test failures, not a pass)")
  fi
fi

if [[ ${#missing[@]} -gt 0 ]]; then
  echo "FATAL: N01/N02 real-execution evidence incomplete or failing, refusing to report this job as a pass:" >&2
  printf '  - %s\n' "${missing[@]}" >&2
  exit 1
fi

echo "N01/N02 real-execution evidence complete: both N01 compiles passed and N02's real JUnit 5 run passed with a non-zero test count."
