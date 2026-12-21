# P053-E3078 N05 JMH bridge-overhead fixture

Standalone Maven module — not a module of the root Appbase reactor (no `<module>` entry anywhere
references this file, same convention as every other fixture under `spikes/P053-E3078/fixtures/`;
see `../../ISOLATION.md`), not installed, not deployed, not published. `groupId`
`com.viveworks.appbase.spike`, same non-colliding convention as N01-N04.

## What this measures, and what it deliberately does not

Per the merged Plan's N05 section ("incremental latency/throughput/allocation cost of
`awaitSingle`, `awaitSingleOrNull`, and `asFlow` versus equivalent direct Reactor consumption,
separated from remote I/O"): a committed [JMH](https://github.com/openjdk/jmh) harness with 6
benchmark arms, all against an **in-memory fixed payload — no network, no disk, no database
anywhere in any arm**, so what is measured is the bridge's own overhead, not I/O variance:

| Arm | What it measures |
|---|---|
| `noop` | Pure JMH harness overhead — no `Mono`/`Flux`/coroutine at all. Isolates the fixed cost every other arm also pays just by being a JMH benchmark. |
| `reactorMonoBlock` | Direct-Reactor control for the single-value arms: `runBlocking { mono.block() }` on the fixed-payload `Mono`. |
| `coroutineAwaitSingle` | `runBlocking { mono.awaitSingle() }` on the same fixed-payload `Mono`. |
| `coroutineAwaitSingleOrNull` | `runBlocking { mono.awaitSingleOrNull() }` on the same fixed-payload `Mono` (payload is always present — this arm measures the bridge call's own cost, not emptiness handling, which N02's probes already cover behaviorally). |
| `reactorFluxCollect` | Direct-Reactor control for the many-value arm: `runBlocking { flux.collectList().block() }` on the fixed-payload `Flux`. |
| `coroutineAsFlow` | `runBlocking { flux.asFlow().toList() }` on the same fixed-payload `Flux`. |

**Every arm above `noop` runs through an identical `runBlocking { ... }` wrapper** — per
EA-EAP-Appbase's 2026-12-21T23:50:00Z review, a bare `.block()` control with no `runBlocking`
around it would attribute the whole coroutine-builder/event-loop cost to the bridge arms, which
is not the Plan's *incremental* bridge overhead. With the wrapper equalized on both sides, the
measured delta between a control and its paired bridge arm isolates exactly one call:
`reactorMonoBlock` vs. `coroutineAwaitSingle`/`coroutineAwaitSingleOrNull` differ only in
`.block()` versus `.awaitSingle()`/`.awaitSingleOrNull()`; `reactorFluxCollect` vs.
`coroutineAsFlow` differ only in `.collectList().block()` versus `.asFlow().toList()`. `noop` is
the separate harness-overhead baseline both control types sit on top of — not itself paired with
any bridge arm. This is exactly the Plan's "no-op and fixed-payload controls": two distinct kinds
of control, not one, and the fixed-payload controls are now genuinely equivalent to their bridge
counterpart except for the one call under test.

**Benchmark classes are Java** (`BridgeOverheadBenchmarks.java`), not Kotlin — JMH's bytecode
generator (annotation-processor based) targets `javac`; the one Kotlin file in this fixture
(`BridgeInvocations.kt`) exposes all five non-`noop` calls — the three named coroutine entry
points and the two `runBlocking`-wrapped direct-Reactor controls — as plain, blocking,
Java-callable static methods, so the benchmark methods can call them like any other Java API. No
hand-rolled bridge — every coroutine call goes through the real
`kotlinx-coroutines-reactor`/`kotlinx-coroutines-reactive` functions.

## Predeclared comparison pairs and recalculation

Before any run, exactly 3 comparison pairs are predeclared (`n05-jmh-bridge-overhead-recalculate.py`
computes only these, from the raw JSON, independently of this fixture's own run):

| Pair | Common control | Bridge arm |
|---|---|---|
| 1 | `reactorMonoBlock` | `coroutineAwaitSingle` |
| 2 | `reactorMonoBlock` | `coroutineAwaitSingleOrNull` |
| 3 | `reactorFluxCollect` | `coroutineAsFlow` |

Each pair is evaluated separately for threads=1 and threads=32 (6 evaluated rows total).
Throughput regression = `(direct − bridge) / direct × 100` (using each entry's `thrpt`-mode
score); allocation increase = `(bridge − direct) / direct × 100` (using each entry's
`·gc.alloc.rate.norm` secondary metric, same mode row for both sides of a pair); sample-time
deltas are reported descriptively, not gated. The conservative option-(a) gate requires **every**
row to show throughput regression ≤10% and allocation increase ≤15% — one row above threshold
means the option-(a) performance gates are not met, full stop, per the Plan's forced-decision
precedence. A threshold miss is itself valid, complete evidence and does **not** fail the CI job;
only missing, invalid, or incomparable data (e.g. a zero denominator) fails closed.

## Protocol (frozen, per the merged Plan — not independently re-chosen here)

- **Thread counts:** 1 and 32 "concurrent logical consumers" — run as two separate full JMH
  invocations (`-t 1`, `-t 32`), each producing its own result file. 32 is a deliberately
  oversubscribed logical count on a CI runner with far fewer physical cores; that is the point
  of "logical," not an error.
- **Iterations/forks:** 5 warmup iterations, 3 forks, 10 measurement iterations — exact Plan
  counts, not substituted for anything smaller.
- **Modes:** `Throughput` and `SampleTime` both, set at the class level
  (`@BenchmarkMode({Mode.Throughput, Mode.SampleTime})`) so both run from one invocation per
  thread count, not a separate pass per mode.
- **Allocation profiling:** JMH's built-in `GCProfiler` (`-prof gc`), giving
  `·gc.alloc.rate.norm` (bytes allocated per op) per arm.
- **Iteration time:** the Plan names iteration *counts* but not iteration *duration* — this
  fixture uses 1-second warmup/measurement iterations (`-w 1s -r 1s`), a deliberate, disclosed
  choice to keep the already-large 6-arm × 2-mode × 2-thread-count × 3-fork matrix's total
  wall-clock bounded, not a substitution for any Plan-specified count.
- **Environment evidence:** real CPU model/topology (`lscpu`), OS release (`/etc/os-release`),
  JDK/Maven versions, and Kotlin/coroutines/Reactor/JMH versions **resolved from the fixture's
  own `mvn dependency:tree`** (not just echoed from `pom.xml` properties — those are what was
  *requested*, the resolved tree is what Maven *actually used*), captured alongside the raw
  results by the hosted job (see `../../ISOLATION.md`). The CPU/OS captured is the hosted CI
  runner's own, disclosed as such — not claimed to be a dedicated, permanently fixed benchmark
  host.
- **Output:** raw JMH JSON (includes `scoreError`/confidence intervals per JMH's own format) plus
  a derived CSV summary, both per thread-count file; plus the independent recalculation's own
  `recalculation.json`/`.csv` (see above) computed only from those two raw JSON files.
- **Materiality thresholds:** evaluated per-row by `n05-jmh-bridge-overhead-recalculate.py`
  against the predeclared pairs above, immediately after each real run — not deferred.
  `N05-DECISION.md` cites these per-row results once they exist; it does not recompute them.

## Running

Per the repository's no-local-builds ruling, **this fixture has never been run on this host.** A
bounded, path-gated hosted job runs it: `n05-jmh-bridge-overhead-evidence` in
`.github/workflows/ci-verify.yml` — see `../../ISOLATION.md` for exactly what it provisions, runs,
and captures.

For a manual/local reproduction (not performed here):

```sh
mvn -f spikes/P053-E3078/fixtures/n05-jmh-bridge-overhead/pom.xml -q package
java -jar spikes/P053-E3078/fixtures/n05-jmh-bridge-overhead/target/benchmarks.jar \
  -wi 5 -i 10 -f 3 -w 1s -r 1s -t 1 -prof gc -rf json -rff results-threads1.json -foe true
java -jar spikes/P053-E3078/fixtures/n05-jmh-bridge-overhead/target/benchmarks.jar \
  -wi 5 -i 10 -f 3 -w 1s -r 1s -t 32 -prof gc -rf json -rff results-threads32.json -foe true
```

## See also

- `../../PROTOCOL.md` §6 — the frozen Current toolchain row this fixture pins (Kotlin `2.5.0`,
  `kotlinx-coroutines-reactor 1.11.0`, `reactor-core 3.6.8`, JDK `25`).
- `../n02-coroutine-probes/README.md` — the same three bridge entry points' *correctness* probes;
  this fixture measures *overhead*, not correctness, and asserts nothing about behavior.
- `../../N05-DECISION.md` — the forced recommendation this fixture's real results feed into.
