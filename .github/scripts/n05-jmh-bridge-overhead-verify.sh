#!/usr/bin/env bash
# Fail-closed completeness check for the N05 JMH bridge-overhead evidence
# n05-jmh-bridge-overhead-run.sh produces. Same discipline as every other N0x verify script in
# this spike: a missing/empty file, a run that silently skipped an arm, or one missing
# confidence/error-bar or GC-allocation data must all fail this job -- none may read as a pass.
# JSON parsing (python3's json module) is inherently order-independent, so this script does not
# repeat the fixed-attribute-order defect n01-n02-real-evidence-verify.sh had.
set -euo pipefail

evidence="${1:?usage: n05-jmh-bridge-overhead-verify.sh <evidence-dir>}"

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

    seen_benchmarks = set()
    seen_pairs = set()
    for entry in entries:
        benchmark = entry.get("benchmark")
        mode = entry.get("mode")
        seen_benchmarks.add(benchmark)
        seen_pairs.add((benchmark, mode))

        primary = entry.get("primaryMetric", {})
        score = primary.get("score")
        score_error = primary.get("scoreError")
        if score is None:
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has no primaryMetric.score")
        if score_error is None:
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has no primaryMetric.scoreError (confidence/error bar)")

        secondary = entry.get("secondaryMetrics", {})
        if not any("gc.alloc" in key for key in secondary):
            missing.append(f"jmh/results-threads{threads}.json: {benchmark} ({mode}) has no gc.alloc.* secondary metric (GC allocation profiling missing)")

    missing_benchmarks = EXPECTED_BENCHMARKS - seen_benchmarks
    if missing_benchmarks:
        missing.append(f"jmh/results-threads{threads}.json: missing benchmark(s) {sorted(missing_benchmarks)}")

    seen_modes = {mode for (_, mode) in seen_pairs}
    missing_modes = EXPECTED_MODES - seen_modes
    if missing_modes:
        missing.append(f"jmh/results-threads{threads}.json: missing mode(s) {sorted(missing_modes)}")

    expected_pairs = {(b, m) for b in EXPECTED_BENCHMARKS for m in EXPECTED_MODES}
    missing_pairs = expected_pairs - seen_pairs
    if missing_pairs:
        missing.append(f"jmh/results-threads{threads}.json: missing (benchmark, mode) pair(s) {sorted(missing_pairs)}")

if missing:
    print("FATAL: N05 JMH evidence incomplete or failing, refusing to report this job as a pass:", file=sys.stderr)
    for item in missing:
        print(f"  - {item}", file=sys.stderr)
    sys.exit(1)

print("N05 JMH bridge-overhead evidence complete: both thread-count runs, all 6 benchmarks, both modes, scoreError and gc.alloc.* present for every entry.")
PY

# --- Derive a CSV summary from the real JSON (no re-run) -- the Plan's "raw JSON/CSV" is one
# real measurement expressed in two formats, not two separate runs. ---
if [[ "$json_check_status" -eq 0 ]]; then
  python3 - "$evidence/jmh" <<'PY'
import csv
import json
import sys
from pathlib import Path

evidence_dir = Path(sys.argv[1])
rows = []
for threads in (1, 32):
    results_file = evidence_dir / f"results-threads{threads}.json"
    entries = json.loads(results_file.read_text())
    for entry in entries:
        primary = entry.get("primaryMetric", {})
        secondary = entry.get("secondaryMetrics", {})
        alloc_key = next((k for k in secondary if "gc.alloc.rate.norm" in k), None)
        rows.append({
            "threads": threads,
            "benchmark": entry.get("benchmark"),
            "mode": entry.get("mode"),
            "score": primary.get("score"),
            "scoreError": primary.get("scoreError"),
            "scoreUnit": primary.get("scoreUnit"),
            "gcAllocRateNorm": secondary.get(alloc_key, {}).get("score") if alloc_key else None,
        })

out_csv = evidence_dir / "results-summary.csv"
with out_csv.open("w", newline="") as f:
    writer = csv.DictWriter(f, fieldnames=["threads", "benchmark", "mode", "score", "scoreError", "scoreUnit", "gcAllocRateNorm"])
    writer.writeheader()
    writer.writerows(rows)
print(f"N05 CSV summary written: {out_csv} ({len(rows)} rows)")
PY
fi

exit "$json_check_status"
