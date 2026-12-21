#!/usr/bin/env bash
# Fail-closed completeness check for the N05 JMH bridge-overhead evidence
# n05-jmh-bridge-overhead-run.sh produces. Same discipline as every other N0x verify script in
# this spike: a missing/empty file, a run that silently skipped an arm, a shape that doesn't
# match the frozen protocol, or one missing confidence/error-bar or GC-allocation data must all
# fail this job -- none may read as a pass. JSON parsing (python3's json module) is inherently
# order-independent, so this script does not repeat the fixed-attribute-order defect
# n01-n02-real-evidence-verify.sh had.
#
# Strengthened per EA-EAP-Appbase's 2026-12-21T23:50:00Z review: exact (not subset) row
# cardinality, exact threads/warmup/measurement/fork shape match, the real exact
# "gc.alloc.rate.norm" key (confirmed directly from JMH 1.37's own GCProfiler.java/
# JSONResultFormat.java source -- it carries no middle-dot or other prefix in the JSON itself,
# despite that prefix appearing only in JMH's human-readable console report) rather than a
# substring match, and a required, validated independent recalculation.
set -euo pipefail

evidence="${1:?usage: n05-jmh-bridge-overhead-verify.sh <evidence-dir>}"
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

build_result="$evidence/jmh/build-result.txt"
if [[ ! -s "$build_result" ]] || ! grep -qx PASS "$build_result"; then
  echo "FATAL: N05 JMH evidence incomplete or failing: jmh/build-result.txt missing or not PASS" >&2
  exit 1
fi

run_result="$evidence/jmh/run-result.txt"
if [[ ! -s "$run_result" ]] || ! grep -qx PASS "$run_result"; then
  echo "FATAL: N05 JMH evidence incomplete or failing: jmh/run-result.txt missing or not PASS" >&2
  cat "$run_result" 2>/dev/null >&2 || true
  exit 1
fi

# --- Require and validate maven-version.txt/metadata.txt/dependency-tree.txt, independently of
# the run script's own checks -- per EA-EAP-Appbase's 2026-12-22T00:18:00Z review, this verify
# script is the final fail-closed gate and must not merely trust that the run succeeded. ---
maven_version_file="$evidence/maven-version.txt"
if [[ ! -s "$maven_version_file" ]] || ! grep -q '^Apache Maven 3\.9\.11' "$maven_version_file"; then
  echo "FATAL: N05 JMH evidence incomplete: maven-version.txt missing, empty, or not Maven 3.9.11" >&2
  exit 1
fi

metadata_file="$evidence/jmh/metadata.txt"
if [[ ! -s "$metadata_file" ]]; then
  echo "FATAL: N05 JMH evidence incomplete: jmh/metadata.txt missing or empty" >&2
  exit 1
fi
for section in \
  '\-\-\- jdk \-\-\-' \
  '\-\-\- maven \-\-\-' \
  '\-\-\- os-release \-\-\-' \
  '\-\-\- uname -a \-\-\-' \
  '\-\-\- lscpu \(CPU model/topology\) \-\-\-' \
  '\-\-\- logical_cpus \(nproc\) \-\-\-' \
  '=== N05 resolved dependency versions'
do
  if ! grep -qE "$section" "$metadata_file"; then
    echo "FATAL: N05 JMH evidence incomplete: jmh/metadata.txt missing expected section matching /$section/" >&2
    exit 1
  fi
done

dependency_tree_file="$evidence/jmh/dependency-tree.txt"
if [[ ! -s "$dependency_tree_file" ]]; then
  echo "FATAL: N05 JMH evidence incomplete: jmh/dependency-tree.txt missing or empty" >&2
  exit 1
fi
resolved_deps_missing=0
for coordinate in \
  'org\.jetbrains\.kotlin:kotlin-stdlib' \
  'org\.jetbrains\.kotlinx:kotlinx-coroutines-core' \
  'io\.projectreactor:reactor-core' \
  'org\.openjdk\.jmh:jmh-core'
do
  if ! grep -qE "${coordinate}:jar:[0-9][^:]*:" "$dependency_tree_file"; then
    echo "FATAL: N05 JMH evidence incomplete: jmh/dependency-tree.txt has no resolved /${coordinate}/ coordinate with a version" >&2
    resolved_deps_missing=1
  fi
done
if [[ "$resolved_deps_missing" -ne 0 ]]; then
  exit 1
fi

json_check_status=0
python3 - "$evidence/jmh" <<'PY' || json_check_status=$?
import json
import sys
from pathlib import Path

evidence_dir = Path(sys.argv[1])

EXPECTED_BENCHMARKS = {
    "com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.noop",
    "com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.reactorMonoBlock",
    "com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.coroutineAwaitSingle",
    "com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.coroutineAwaitSingleOrNull",
    "com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.reactorFluxCollect",
    "com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.coroutineAsFlow",
}
EXPECTED_MODES = {"thrpt", "sample"}
EXPECTED_PAIRS = {(b, m) for b in EXPECTED_BENCHMARKS for m in EXPECTED_MODES}  # exactly 12
# The exact JSON key JMH's own GCProfiler.java/JSONResultFormat.java write -- no "·" prefix in
# the JSON itself (that prefix is console-report-only), confirmed directly against JMH 1.37
# source, not assumed.
GC_ALLOC_RATE_NORM = "gc.alloc.rate.norm"

missing = []

for threads in (1, 32):
    results_file = evidence_dir / f"results-threads{threads}.json"
    if not results_file.is_file() or results_file.stat().st_size == 0:
        missing.append(f"jmh/results-threads{threads}.json (missing or empty)")
        continue
    try:
        entries = json.loads(results_file.read_text())
    except json.JSONDecodeError as exc:
        missing.append(f"jmh/results-threads{threads}.json (not valid JSON: {exc})")
        continue
    if not isinstance(entries, list) or not entries:
        missing.append(f"jmh/results-threads{threads}.json (no benchmark entries)")
        continue

    if len(entries) != 12:
        missing.append(f"jmh/results-threads{threads}.json: expected exactly 12 entries "
                        f"(6 benchmarks x 2 modes), found {len(entries)}")

    seen_pairs = set()
    for entry in entries:
        benchmark = entry.get("benchmark")
        mode = entry.get("mode")
        pair = (benchmark, mode)
        if pair in seen_pairs:
            missing.append(f"jmh/results-threads{threads}.json: duplicate (benchmark, mode) row {pair}")
        seen_pairs.add(pair)

        if entry.get("threads") != threads:
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has "
                            f"threads={entry.get('threads')!r}, expected {threads} "
                            f"(filename/content threads mismatch)")
        if entry.get("warmupIterations") != 5:
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has "
                            f"warmupIterations={entry.get('warmupIterations')!r}, expected 5")
        if entry.get("measurementIterations") != 10:
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has "
                            f"measurementIterations={entry.get('measurementIterations')!r}, expected 10")
        if entry.get("forks") != 3:
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has "
                            f"forks={entry.get('forks')!r}, expected 3")
        if entry.get("warmupTime") != "1 s":
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has "
                            f"warmupTime={entry.get('warmupTime')!r}, expected '1 s'")
        if entry.get("measurementTime") != "1 s":
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has "
                            f"measurementTime={entry.get('measurementTime')!r}, expected '1 s'")

        primary = entry.get("primaryMetric", {})
        score = primary.get("score")
        score_error = primary.get("scoreError")
        if not isinstance(score, (int, float)):
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has no "
                            f"numeric primaryMetric.score ({score!r})")
        if not isinstance(score_error, (int, float)):
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has no "
                            f"numeric primaryMetric.scoreError (confidence/error bar) ({score_error!r})")

        secondary = entry.get("secondaryMetrics", {})
        alloc_metric = secondary.get(GC_ALLOC_RATE_NORM)
        if not isinstance(alloc_metric, dict) or not isinstance(alloc_metric.get("score"), (int, float)):
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has no exact "
                            f"'{GC_ALLOC_RATE_NORM}' secondary metric with a numeric score "
                            f"(GC allocation profiling missing or misnamed)")

    extra_pairs = seen_pairs - EXPECTED_PAIRS
    if extra_pairs:
        missing.append(f"jmh/results-threads{threads}.json: unexpected (benchmark, mode) row(s) {sorted(extra_pairs)}")
    missing_pairs = EXPECTED_PAIRS - seen_pairs
    if missing_pairs:
        missing.append(f"jmh/results-threads{threads}.json: missing (benchmark, mode) pair(s) {sorted(missing_pairs)}")

if missing:
    print("FATAL: N05 JMH evidence incomplete or failing, refusing to report this job as a pass:", file=sys.stderr)
    for item in missing:
        print(f"  - {item}", file=sys.stderr)
    sys.exit(1)

print("N05 JMH bridge-overhead evidence complete: both thread-count runs, exactly 12 unique "
      "(benchmark, mode) rows each, threads/warmup/measurement/forks match the frozen protocol, "
      "scoreError and the exact gc.alloc.rate.norm metric present for every entry.")
PY

# --- Independent recalculation: required and validated, not optional. A nonzero exit here means
# missing/invalid/incomparable data (including a scoreUnit mismatch within a predeclared pair,
# which the recalculation script itself checks) -- that fails this job closed. A threshold MISS
# is not a nonzero exit; it is valid, complete evidence recorded inside recalculation.json/.csv. ---
recalc_status=0
if [[ "$json_check_status" -eq 0 ]]; then
  python3 "$script_dir/n05-jmh-bridge-overhead-recalculate.py" "$evidence/jmh" || recalc_status=$?
  if [[ "$recalc_status" -ne 0 ]]; then
    echo "FATAL: N05 independent recalculation found missing/invalid/incomparable data (see above)" >&2
  else
    recalc_json="$evidence/jmh/recalculation.json"
    recalc_csv="$evidence/jmh/recalculation.csv"
    if [[ ! -s "$recalc_json" ]] || [[ ! -s "$recalc_csv" ]]; then
      echo "FATAL: N05 recalculation reported success but recalculation.json/.csv missing or empty" >&2
      recalc_status=1
    elif ! python3 -c "
import json, sys
d = json.load(open('$recalc_json'))
rows = d.get('rows', [])
threshold_rows = [r for r in rows if 'pass' in r]
assert len(rows) == 18, f'expected 18 recalculation rows, found {len(rows)}'
assert len(threshold_rows) == 12, f'expected 12 threshold rows (throughput+allocation x 3 pairs x 2 threads), found {len(threshold_rows)}'
assert d.get('errors') == [], f'recalculation.json records non-empty errors despite exit 0: {d.get(\"errors\")}'
" 2>/tmp/n05-recalc-validate-err; then
      cat /tmp/n05-recalc-validate-err >&2
      echo "FATAL: N05 recalculation.json failed shape validation" >&2
      recalc_status=1
    fi
  fi
fi

# --- Derive a CSV summary from the real raw JSON (no re-run) -- the Plan's "raw JSON/CSV" is one
# real measurement expressed in two formats, not two separate runs. ---
if [[ "$json_check_status" -eq 0 ]] && [[ "$recalc_status" -eq 0 ]]; then
  python3 - "$evidence/jmh" <<'PY'
import csv
import json
import sys
from pathlib import Path

evidence_dir = Path(sys.argv[1])
GC_ALLOC_RATE_NORM = "gc.alloc.rate.norm"
rows = []
for threads in (1, 32):
    results_file = evidence_dir / f"results-threads{threads}.json"
    entries = json.loads(results_file.read_text())
    for entry in entries:
        primary = entry.get("primaryMetric", {})
        secondary = entry.get("secondaryMetrics", {})
        alloc_metric = secondary.get(GC_ALLOC_RATE_NORM, {})
        rows.append({
            "threads": threads,
            "benchmark": entry.get("benchmark"),
            "mode": entry.get("mode"),
            "score": primary.get("score"),
            "scoreError": primary.get("scoreError"),
            "scoreUnit": primary.get("scoreUnit"),
            "gcAllocRateNorm": alloc_metric.get("score"),
        })

out_csv = evidence_dir / "results-summary.csv"
with out_csv.open("w", newline="") as f:
    writer = csv.DictWriter(f, fieldnames=["threads", "benchmark", "mode", "score", "scoreError", "scoreUnit", "gcAllocRateNorm"])
    writer.writeheader()
    writer.writerows(rows)
print(f"N05 CSV summary written: {out_csv} ({len(rows)} rows)")
PY
fi

if [[ "$json_check_status" -ne 0 ]]; then
  exit "$json_check_status"
fi
exit "$recalc_status"
