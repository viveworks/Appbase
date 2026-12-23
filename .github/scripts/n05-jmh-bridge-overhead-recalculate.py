#!/usr/bin/env python3
"""Independent recalculation for the N05 JMH bridge-overhead evidence, per EA-EAP-Appbase's
2026-12-21T23:50:00Z review and the merged Plan's N05 section.

Consumes ONLY the two raw JMH JSON files this fixture's hosted run produces
(results-threads1.json, results-threads32.json) and nothing else -- no re-run, no other input.
Predeclared comparison pairs (fixed before any run, not chosen after seeing results):

  1. reactorMonoBlock          (common Mono control)  vs  coroutineAwaitSingle
  2. reactorMonoBlock          (common Mono control)  vs  coroutineAwaitSingleOrNull
  3. reactorFluxCollect        (Flux control)          vs  coroutineAsFlow

For each pair, separately for threads=1 and threads=32:
  - throughput regression pct = (direct - bridge) / direct * 100, using each side's "thrpt"-mode
    primaryMetric.score (positive = bridge is slower/worse).
  - allocation increase pct   = (bridge - direct) / direct * 100, using each side's real
    "gc.alloc.rate.norm" secondaryMetrics entry on the "thrpt"-mode row (positive = bridge
    allocates more).
  - sample-time delta pct (descriptive only, never gated) = (bridge - direct) / direct * 100,
    using each side's "sample"-mode primaryMetric.score.

The exact Java string literal "gc.alloc.rate.norm" (confirmed directly from JMH 1.37's own
GCProfiler.java source -- no middle-dot or other prefix is actually in the JSON key, despite
that prefix appearing only in JMH's human-readable console report) is required, present, and
numeric for every row used in a comparison -- not merely any key containing "gc.alloc". Its real
scoreUnit is read from the JSON (never hard-coded), required non-empty, and required to match
between the direct and bridge side of a pair before the allocation percentage is computed.

Primary-metric units are also read and validated, never assumed silently: per the benchmark
class's real `@OutputTimeUnit(TimeUnit.MICROSECONDS)` (confirmed directly from
BridgeOverheadBenchmarks.java, and from JMH 1.37's own ThroughputResult.java/
SampleTimeResult.java source -- "ops/" + tuToString and tuToString + "/op" respectively), every
`thrpt`-mode row's primaryMetric.scoreUnit must be exactly "ops/us" and every `sample`-mode row's
must be exactly "us/op"; any other value is a real unexpected unit and fails closed rather than
being silently compared.

A threshold MISS (a real, computed percentage that exceeds 10%/15%) is valid, complete evidence
and exits 0 -- it is not a script failure. Missing/invalid/incomparable data (a benchmark or mode
row absent, a non-numeric score, an empty or mismatched score/allocation unit, an unexpected
primary unit, or a zero denominator) IS a script failure (exit 1) -- handled explicitly, never
silently divided through.
"""
import json
import sys
from pathlib import Path

GC_ALLOC_RATE_NORM = "gc.alloc.rate.norm"
EXPECTED_UNIT_BY_MODE = {"thrpt": "ops/us", "sample": "us/op"}

PAIRS = [
    ("reactorMonoBlock", "coroutineAwaitSingle"),
    ("reactorMonoBlock", "coroutineAwaitSingleOrNull"),
    ("reactorFluxCollect", "coroutineAsFlow"),
]
THROUGHPUT_THRESHOLD_PCT = 10.0
ALLOCATION_THRESHOLD_PCT = 15.0


def qualified(name):
    return f"com.viveworks.appbase.spike.kotlin.n05.BridgeOverheadBenchmarks.{name}"


def index_entries(entries):
    """Returns {(benchmark_simple_name, mode): entry}; fails the caller's intent if duplicates exist."""
    index = {}
    for entry in entries:
        benchmark = entry.get("benchmark", "")
        simple = benchmark.rsplit(".", 1)[-1] if benchmark else ""
        mode = entry.get("mode")
        index[(simple, mode)] = entry
    return index


def primary_score(entry, mode):
    primary = entry.get("primaryMetric", {})
    score = primary.get("score")
    unit = primary.get("scoreUnit")
    if not isinstance(score, (int, float)):
        return None, None, f"primaryMetric.score is not numeric ({score!r})"
    if not isinstance(unit, str) or not unit:
        return None, None, f"primaryMetric.scoreUnit is missing or empty ({unit!r})"
    expected = EXPECTED_UNIT_BY_MODE.get(mode)
    if expected is not None and unit != expected:
        return None, None, (f"primaryMetric.scoreUnit is {unit!r} for mode={mode!r}, expected "
                             f"{expected!r} (real unexpected unit, not compared)")
    return score, unit, None


def alloc_score(entry):
    secondary = entry.get("secondaryMetrics", {})
    metric = secondary.get(GC_ALLOC_RATE_NORM)
    if metric is None:
        return None, None, f"secondaryMetrics has no exact '{GC_ALLOC_RATE_NORM}' key"
    score = metric.get("score")
    if not isinstance(score, (int, float)):
        return None, None, f"secondaryMetrics['{GC_ALLOC_RATE_NORM}'].score is not numeric ({score!r})"
    unit = metric.get("scoreUnit")
    if not isinstance(unit, str) or not unit:
        return None, None, f"secondaryMetrics['{GC_ALLOC_RATE_NORM}'].scoreUnit is missing or empty ({unit!r})"
    return score, unit, None


def pct(direct, bridge, direction):
    if direct == 0:
        return None, "zero denominator (direct score is 0)"
    if direction == "throughput":
        value = (direct - bridge) / direct * 100.0
    else:
        value = (bridge - direct) / direct * 100.0
    return value, None


def recalculate(evidence_dir: Path):
    rows = []
    errors = []

    for threads in (1, 32):
        results_file = evidence_dir / f"results-threads{threads}.json"
        if not results_file.is_file() or results_file.stat().st_size == 0:
            errors.append(f"threads={threads}: {results_file.name} missing or empty")
            continue
        try:
            entries = json.loads(results_file.read_text())
        except json.JSONDecodeError as exc:
            errors.append(f"threads={threads}: {results_file.name} not valid JSON ({exc})")
            continue
        index = index_entries(entries)

        for direct_name, bridge_name in PAIRS:
            pair_label = f"{direct_name}_vs_{bridge_name}"

            direct_thrpt = index.get((direct_name, "thrpt"))
            bridge_thrpt = index.get((bridge_name, "thrpt"))
            direct_sample = index.get((direct_name, "sample"))
            bridge_sample = index.get((bridge_name, "sample"))

            if direct_thrpt is None or bridge_thrpt is None:
                errors.append(f"threads={threads} pair={pair_label}: missing thrpt-mode row for "
                               f"{'direct' if direct_thrpt is None else 'bridge'} benchmark")
                continue
            if direct_sample is None or bridge_sample is None:
                errors.append(f"threads={threads} pair={pair_label}: missing sample-mode row for "
                               f"{'direct' if direct_sample is None else 'bridge'} benchmark")
                continue

            direct_score, direct_unit, err = primary_score(direct_thrpt, "thrpt")
            if err:
                errors.append(f"threads={threads} pair={pair_label} ({direct_name}, thrpt): {err}")
                continue
            bridge_score, bridge_unit, err = primary_score(bridge_thrpt, "thrpt")
            if err:
                errors.append(f"threads={threads} pair={pair_label} ({bridge_name}, thrpt): {err}")
                continue
            if direct_unit != bridge_unit:
                errors.append(f"threads={threads} pair={pair_label}: mismatched thrpt scoreUnit "
                               f"({direct_unit!r} vs {bridge_unit!r}) -- not a valid comparison")
                continue

            throughput_pct, err = pct(direct_score, bridge_score, "throughput")
            if err:
                errors.append(f"threads={threads} pair={pair_label} throughput: {err}")
                continue
            rows.append({
                "pair": pair_label, "threads": threads, "metric": "throughput",
                "direct_score": direct_score, "bridge_score": bridge_score, "score_unit": direct_unit,
                "regression_pct": round(throughput_pct, 4), "threshold_pct": THROUGHPUT_THRESHOLD_PCT,
                "pass": throughput_pct <= THROUGHPUT_THRESHOLD_PCT,
            })

            direct_alloc, direct_alloc_unit, err = alloc_score(direct_thrpt)
            if err:
                errors.append(f"threads={threads} pair={pair_label} allocation ({direct_name}): {err}")
                continue
            bridge_alloc, bridge_alloc_unit, err = alloc_score(bridge_thrpt)
            if err:
                errors.append(f"threads={threads} pair={pair_label} allocation ({bridge_name}): {err}")
                continue
            if direct_alloc_unit != bridge_alloc_unit:
                errors.append(f"threads={threads} pair={pair_label}: mismatched allocation scoreUnit "
                               f"({direct_alloc_unit!r} vs {bridge_alloc_unit!r}) -- not a valid comparison")
                continue

            allocation_pct, err = pct(direct_alloc, bridge_alloc, "allocation")
            if err:
                errors.append(f"threads={threads} pair={pair_label} allocation: {err}")
                continue
            rows.append({
                "pair": pair_label, "threads": threads, "metric": "allocation",
                "direct_score": direct_alloc, "bridge_score": bridge_alloc, "score_unit": direct_alloc_unit,
                "increase_pct": round(allocation_pct, 4), "threshold_pct": ALLOCATION_THRESHOLD_PCT,
                "pass": allocation_pct <= ALLOCATION_THRESHOLD_PCT,
            })

            direct_sample_score, direct_sample_unit, err = primary_score(direct_sample, "sample")
            if err:
                errors.append(f"threads={threads} pair={pair_label} sample ({direct_name}): {err}")
                continue
            bridge_sample_score, bridge_sample_unit, err = primary_score(bridge_sample, "sample")
            if err:
                errors.append(f"threads={threads} pair={pair_label} sample ({bridge_name}): {err}")
                continue
            if direct_sample_unit != bridge_sample_unit:
                errors.append(f"threads={threads} pair={pair_label}: mismatched sample scoreUnit "
                               f"({direct_sample_unit!r} vs {bridge_sample_unit!r})")
                continue
            sample_pct, err = pct(direct_sample_score, bridge_sample_score, "sample")
            if err:
                errors.append(f"threads={threads} pair={pair_label} sample: {err}")
                continue
            rows.append({
                "pair": pair_label, "threads": threads, "metric": "sample_time",
                "direct_score": direct_sample_score, "bridge_score": bridge_sample_score,
                "score_unit": direct_sample_unit, "delta_pct": round(sample_pct, 4),
                "descriptive": True,
            })

    return rows, errors


def main():
    if len(sys.argv) != 2:
        print("usage: n05-jmh-bridge-overhead-recalculate.py <evidence-jmh-dir>", file=sys.stderr)
        return 2
    evidence_dir = Path(sys.argv[1])

    rows, errors = recalculate(evidence_dir)

    threshold_rows = [r for r in rows if "pass" in r]
    option_a_performance_gates_pass = bool(threshold_rows) and all(r["pass"] for r in threshold_rows)

    output = {
        "pairs_predeclared": [f"{d}_vs_{b}" for d, b in PAIRS],
        "rows": rows,
        "option_a_performance_gates_pass": option_a_performance_gates_pass,
        "errors": errors,
    }

    out_json = evidence_dir / "recalculation.json"
    out_json.write_text(json.dumps(output, indent=2))

    import csv
    out_csv = evidence_dir / "recalculation.csv"
    fieldnames = ["pair", "threads", "metric", "direct_score", "bridge_score", "score_unit",
                  "regression_pct", "increase_pct", "delta_pct", "threshold_pct", "pass", "descriptive"]
    with out_csv.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        for row in rows:
            writer.writerow({k: row.get(k, "") for k in fieldnames})

    if errors:
        print("N05 recalculation found incomparable/missing/invalid data:", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1

    print(f"N05 recalculation complete: {len(rows)} rows computed, "
          f"option_a_performance_gates_pass={option_a_performance_gates_pass}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
