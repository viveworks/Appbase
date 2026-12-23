#!/usr/bin/env bash
# Fail-closed completeness check for the N04 coroutine-showcase evidence
# n04-coroutine-showcase-run.sh produces. Same discipline as n01-n02-real-evidence-verify.sh
# (after its own 2026-12-21 fix): a missing/empty file, a test run that reports zero tests, or
# one that reports fewer classes/tests than both real test classes genuinely contain must all
# fail this job -- none of them may read as a pass. Parses each <testsuite ...> attribute
# independently rather than matching one fixed-order combined pattern -- the prior parser in
# this spike assumed a fixed order (tests, skipped, failures, errors) that did not match the
# real order (tests, errors, skipped, failures, flakes) and silently aborted under set -e before
# ever printing its own diagnostic; this script does not repeat that defect.
set -euo pipefail

evidence="${1:?usage: n04-coroutine-showcase-verify.sh <evidence-dir>}"
missing=()

result_file="$evidence/showcase/test-result.txt"
if [[ ! -s "$result_file" ]]; then
  missing+=("showcase/test-result.txt (missing or empty)")
elif ! grep -qx PASS "$result_file"; then
  missing+=("showcase/test-result.txt (no PASS line)")
fi

surefire_reports_dir="$evidence/showcase/surefire-reports"
smoke_class="com.viveworks.appbase.example.reactornetty.TasksQuickstartSmokeTest"
showcase_class="com.viveworks.appbase.example.reactornetty.CoroutineShowcaseTest"

shopt -s nullglob
surefire_xml_files=("$surefire_reports_dir"/*.xml)
shopt -u nullglob

if [[ ! -d "$surefire_reports_dir" ]] || [[ "${#surefire_xml_files[@]}" -eq 0 ]]; then
  missing+=("showcase/surefire-reports/*.xml (missing -- no real surefire report produced)")
else
  total_tests=0
  total_failures=0
  total_errors=0
  total_skipped=0
  # No associative arrays (bash 3.2 portability, same reasoning as every other script in this
  # spike): exactly 2 required classes, tracked as two plain flags.
  seen_smoke_class=0
  seen_showcase_class=0

  for xml in "$surefire_reports_dir"/*.xml; do
    [[ -f "$xml" ]] || continue
    header="$(grep -o '<testsuite [^>]*>' "$xml" | head -1)" || true
    if [[ -z "$header" ]]; then
      missing+=("$(basename "$xml") (no <testsuite ...> element found)")
      continue
    fi
    tests="$(grep -o 'tests="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    failures="$(grep -o 'failures="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    errors="$(grep -o 'errors="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    skipped="$(grep -o 'skipped="[0-9]*"' <<<"$header" | head -1 | grep -o '[0-9]*')" || true
    name="$(grep -o 'name="[^"]*"' <<<"$header" | head -1 | sed -E 's/^name="(.*)"$/\1/')" || true
    if [[ -z "$tests" || -z "$failures" || -z "$errors" || -z "$skipped" || -z "$name" ]]; then
      missing+=("$(basename "$xml") (tests/failures/errors/skipped/name attribute not found)")
      continue
    fi
    if [[ "$name" == "$smoke_class" ]]; then
      seen_smoke_class=1
    elif [[ "$name" == "$showcase_class" ]]; then
      seen_showcase_class=1
    fi
    total_tests=$((total_tests + tests))
    total_failures=$((total_failures + failures))
    total_errors=$((total_errors + errors))
    total_skipped=$((total_skipped + skipped))
  done

  echo "N04 real surefire totals: tests=$total_tests failures=$total_failures errors=$total_errors skipped=$total_skipped" \
    | tee "$evidence/showcase/surefire-totals.txt"

  if [[ "$seen_smoke_class" -ne 1 ]]; then
    missing+=("surefire-reports (required class $smoke_class did not report any result)")
  fi
  if [[ "$seen_showcase_class" -ne 1 ]]; then
    missing+=("surefire-reports (required class $showcase_class did not report any result)")
  fi

  if [[ "$total_tests" -ne 5 ]]; then
    missing+=("surefire-reports (reported $total_tests tests, expected exactly 5: 1 from TasksQuickstartSmokeTest + 4 from CoroutineShowcaseTest)")
  fi
  if [[ "$total_failures" -gt 0 || "$total_errors" -gt 0 || "$total_skipped" -gt 0 ]]; then
    missing+=("surefire-reports (tests=$total_tests failures=$total_failures errors=$total_errors skipped=$total_skipped -- not a clean pass)")
  fi
fi

if [[ ${#missing[@]} -gt 0 ]]; then
  echo "FATAL: N04 coroutine-showcase evidence incomplete or failing, refusing to report this job as a pass:" >&2
  printf '  - %s\n' "${missing[@]}" >&2
  exit 1
fi

echo "N04 coroutine-showcase evidence complete: both real test classes ran, exactly 5 tests, zero failures/errors/skips."
