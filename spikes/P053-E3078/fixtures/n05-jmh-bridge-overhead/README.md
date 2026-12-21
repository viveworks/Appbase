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
| `reactorMonoBlock` | Direct-Reactor control for the single-value arms: `Mono.just(PAYLOAD).block()`. |
| `coroutineAwaitSingle` | `kotlinx.coroutines.reactor.awaitSingle()` on the same fixed-payload `Mono`. |
| `coroutineAwaitSingleOrNull` | `kotlinx.coroutines.reactor.awaitSingleOrNull()` on the same fixed-payload `Mono` (payload is always present — this arm measures the bridge call's own cost, not emptiness handling, which N02's probes already cover behaviorally). |
| `reactorFluxCollect` | Direct-Reactor control for the many-value arm: `Flux.fromIterable(PAYLOAD_LIST).collectList().block()`. |
| `coroutineAsFlow` | `kotlinx.coroutines.reactive.asFlow()` + `toList()` on the same fixed-payload `Flux`. |

`reactorMonoBlock` is the control for both `coroutineAwaitSingle` and `coroutineAwaitSingleOrNull`
(both consume one value from an equivalent `Mono`); `reactorFluxCollect` is the control for
`coroutineAsFlow`. `noop` is the harness-overhead baseline both control types sit on top of. This
is exactly the Plan's "no-op and fixed-payload controls" — two distinct kinds of control, not one.

**Benchmark classes are Java** (`BridgeOverheadBenchmarks.java`), not Kotlin — JMH's bytecode
generator (annotation-processor based) targets `javac`; the one Kotlin file in this fixture
(`BridgeInvocations.kt`) exists only to expose the three named coroutine entry points as plain,
blocking, Java-callable static methods (`runBlocking { ... }` inside each), so the benchmark
methods can call them like any other Java API. No hand-rolled bridge — every coroutine call goes
through the real `kotlinx-coroutines-reactor`/`kotlinx-coroutines-reactive` functions.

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
- **Metadata:** pinned CPU/JDK/OS/Kotlin/coroutines/Reactor versions captured alongside the raw
  results by the hosted job (see `../../ISOLATION.md`), not invented after the fact.
- **Output:** raw JMH JSON (includes `scoreError`/confidence intervals per JMH's own format) plus
  a derived CSV summary — both per thread-count file.
- **Materiality thresholds** (not evaluated here — this fixture only produces raw measurements;
  scoring against the predeclared 10% throughput / 15% allocation thresholds is `N05-DECISION.md`'s
  job, done only after real hosted results exist, per the owning ruling).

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
