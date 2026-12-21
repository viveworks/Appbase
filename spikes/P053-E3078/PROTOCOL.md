# P053-E3078 Kotlin Integration Investigation — Frozen Protocol (N01)

Status: **FROZEN 2026-12-21 — checksum in `FREEZE.md`.** The two toolchain sub-items §6
previously left `TO-CONFIRM` are now resolved against primary official sources; §6 also
records one real, unresolved compatibility gap as a live finding rather than a blocker (see
§6's "real gap" note) — recording it is what closes this freeze, not hiding it. No N02–N05
result may be scored before `FREEZE.md`'s checksum (Plan §"Pre-results sample and decision
protocol").

Authority: Appbase#3078, Spec+Plan PR #3088 (merged `7b69b22baf4c19d13c80bd0294bbbeb5ec79efc3`),
`docs/planning/2.0.0/architecture/09-multi-language-strategy.md` §9.1.

## 1. Time/budget

Ten working days, 80 engineer-hours max, zero paid external services. Clock starts when this
file's checksum is recorded in `FREEZE.md`.

## 2. Named API inventory (verified against real source, not the Plan's prose paraphrase)

Verified at `viveworks/Appbase` branch `P09-E3078-kotlin-integration-investigation`
(base `develop`@`804849a37c7e57dd293f47cdac5f1a87c2d4fe48`):

| API | Module | Real signature | Source-shape coverage |
|---|---|---|---|
| `ReactiveR2dbcAccessor.query` | `appbase-client-r2dbc` | `<T> Flux<T> query(String op, String sql, BiFunction<Row,RowMetadata,T> mapper, Object... binds)` | bounded `Flux`, JDK SAM (`BiFunction`), varargs |
| `ReactiveR2dbcAccessor.update` | `appbase-client-r2dbc` | `Mono<Long> update(String op, String sql, Object... binds)` | single-value `Mono`, varargs |
| `ReactiveR2dbcAccessor.inTransaction` | `appbase-client-r2dbc` | `<T> Mono<T> inTransaction(String op, Function<ReactiveSqlSession,Publisher<T>> work)` | single-value `Mono`, JDK SAM (`Function`), lifecycle (tx begin/commit/rollback) |
| `ReactiveRedisAccessor.command` | `appbase-client-redis` | `<T> Mono<T> command(String op, Function<RedisReactiveCommands<String,String>,Publisher<T>> fn)` | single-value `Mono`, JDK SAM |
| `ReactiveRedisAccessor.commandMany` | `appbase-client-redis` | `<T> Flux<T> commandMany(String op, Function<RedisReactiveCommands<String,String>,Publisher<T>> fn)` | unbounded `Flux`, JDK SAM |
| `ReactiveZooKeeperAccessor.getData` | `appbase-client-zookeeper` | `Mono<byte[]> getData(String op, String path)` | single-value `Mono`, error path (`NoNodeException` etc.) |
| `ReactiveZooKeeperAccessor.delete` | `appbase-client-zookeeper` | `Mono<Void> delete(String op, String path)` | empty/`Void` `Mono` |
| `ReactiveZooKeeperAccessor.getChildren` | `appbase-client-zookeeper` | `Mono<List<String>> getChildren(String op, String path)` | single-value `Mono` of a collection |
| `NettyWebExchange.readBody` | `appbase-bootstrap-reactor-netty` | `Mono<byte[]> readBody()` | single-value `Mono`, request lifecycle |
| `NettyWebExchange.writeJson` | `appbase-bootstrap-reactor-netty` | `Mono<Void> writeJson(Object body)` | empty/`Void` `Mono`, response lifecycle |
| `NettyWebExchange.writeStream` | `appbase-bootstrap-reactor-netty` | `<T> Mono<Void> writeStream(Flux<T> body)` | hot/cold `Flux` consumed internally, backpressure |
| `NettyWebExchange.queryParam`/`header`/`cookie` | `appbase-bootstrap-reactor-netty` | `@Nullable String ...(String name)` — `javax.annotation.Nullable`, **method-level, not type-use/JSpecify** | nullability friction surface |

Controlled publishers wrap these real calls (per Plan) to add bounded/unbounded and hot/cold
`Flux`, tenant/auth Reactor `Context`, cancel-before-subscribe, and terminal races, without
replacing the real APIs.

### Constructor/builder shape (real evidence, not assumed)

All four accessor constructors take 3–4 positional parameters (`AppbaseCore`, `ReactorService`,
`ReactiveOperationConfiguration`, plus one accessor-specific `Supplier`/connection dependency) —
no builder type exists on any of the four classes. The root POM's `maven-compiler-plugin`
configuration does **not** set `<parameters>true</parameters>` (checked: no `-parameters` flag
anywhere in `pom.xml`), so **Kotlin cannot call any of these constructors or methods with named
arguments** — it must use positional calls for every multi-arg signature above. This is a real,
reproducible Medium friction candidate (repeats across all 4 modules => meets the Plan's
repetition rule), to be scored, not assumed Critical/High.

## 3. Severity/repetition rubric (verbatim from Plan, not restated loosely)

- **Critical** = semantic corruption/leak. **High** = unsafe or no reasonable Kotlin use.
  **Medium** = repeated boilerplate/error-prone workaround. **Low** = cosmetic.
- **Repetition** = the same root cause in at least 3 APIs across at least 2 modules.

## 4. Raw observation schema

Each friction row in `FRICTION-LEDGER.md` records exactly these columns, no others:
`id | api/signature | reproduction (file:line or fixture path) | compiler/toolchain used |
frequency (module count, API count) | workaround | ownership (Appbase surface vs Kotlin
language/stdlib) | severity`. A row with any column empty is not a valid observation.

## 5. Decision protocol (verbatim precedence from Plan §"Pre-results sample and decision protocol")

Score weights: correctness 40%, ergonomics 20%, maintenance 15%, performance 15%,
dependency/toolchain cost 10%.

1. **(c) targeted Java API fixes** if ≥3 High/Critical findings across 2 modules are rooted in
   the Java surface and targeted compatible changes remove ≥70% of them.
2. Otherwise **(a) first-class `appbase-kotlin`** only if all correctness traces pass, repeated
   High/Medium friction spans ≥3 modules, adapters remove ≥70% of that friction, min/current
   compatibility passes, bridge throughput regression ≤10%, allocation increase ≤15%, and
   maintenance/dependency score ≥18/25.
3. Otherwise **(b) interop-only documentation.**

No fourth option, no threshold change after results.

## 6. Pinned toolchain rows — CLOSED 2026-12-21, checksum in `FREEZE.md`

Both items this section previously left `TO-CONFIRM` are now resolved against primary official
sources (fetched directly, not secondhand), per EA-EAP-Appbase's 2026-12-21T01:59Z instruction to
use only authoritative upstream documentation and preserve uncertainty where it genuinely isn't
established. One real, load-bearing gap remains and is recorded as such below, not papered over.

| Row | Kotlin compiler/language/API | `kotlinx-coroutines-reactor` | `reactor-core` | Gradle | Maven | JDK |
|---|---|---|---|---|---|---|
| **Minimum** | `2.4.0` | `1.11.0` | `3.6.8` (Appbase's own managed version; satisfies 1.11.0's declared `3.4.1` floor — Reactor's own 3.x compatibility promise, not independently re-verified here) | `9.1.0` (corrected 2026-12-21, see note below — the Plan's named `8.14.3` cannot run on JDK 25 at all) | `3.9.11` (Plan; independently checked, no JDK-25 blocker found, see note) | `25` |
| **Current** | `2.5.0` | `1.11.0` (same artifact — see gap below) | `3.6.8` | `9.1.0` (same correction) | `3.9.11` | `25` |

### Gradle correction (2026-12-21) — the Plan's named `8.14.3` cannot run on JDK 25 at all

Verified directly against Gradle's own official compatibility matrix
(docs.gradle.org/current/userguide/compatibility.html, "Java Compatibility" table): Java 25 needs
Gradle `9.1.0` for **both** columns — "Support for toolchains" and "Support for running Gradle" —
with no earlier version listed for either. Gradle `8.14.x` is documented only up to Java `24`
("`| 24 | 8.14 | 8.14 and after |`"; no `25` row maps to `8.14.x` in either column). This is a
genuine, load-bearing correction, not a cosmetic note: with the Plan's named `8.14.3`, the
Gradle fixture could neither run its own daemon on this repo's JDK `25` build environment, nor
even target JDK `25` as a toolchain — the fixture would simply fail to start, for a reason
unrelated to anything Kotlin-specific this spike is actually investigating. `9.1.0` is the
earliest version with documented support for both; a later `9.x` may exist by the time N03 runs
and should be preferred if so (the Plan's candidate was never meant to be exact to the patch, and
`9.1.0` is itself already superseded in the matrix by `9.4.0`/Java 26 and `9.8.0`/Java 27 rows,
confirming the 9.x line is actively current).

Citations: docs.gradle.org/current/userguide/compatibility.html (table rows for Java 24/25/26/27);
docs.gradle.org/8.14.3/release-notes.html and .../8.14.4/release-notes.html (both say "With this
release, Gradle supports Java 24" verbatim, neither claims Java 25 daemon support, and 8.14.4's
only Java-25-adjacent entry is a backport issue reference, not a supported-daemon claim);
blog.gradle.org/gradle-is-javamaxxing ("Java 25 in 9.1.0 (released two days after JDK 25 GA)").

**Maven, independently checked twice, no equivalent blocker found:** Maven `3.9.11`'s own release
notes flag only a deprecation *warning* for a Guice method on JDK 24 (MNG-8760, apache JIRA —
status Open/Unresolved, but the reporter's own pasted output shows Maven running a full build to
completion on JDK 24.0.1 after printing the warning; it is not a startup failure), not a run
failure. `3.9.12` fixes unrelated regressions from `3.9.11` and adds a plugin Java-version check.
**Direct follow-up check (2026-12-21, in response to the Gradle finding above — given Gradle
*does* version-gate each new JDK, I re-checked rather than assuming Maven's architecture is
immune):** maven.apache.org/install.html, /download.cgi, and /docs/history.html all state only a
*minimum* JDK ("requires JDK 8 or above to execute"), never a maximum/ceiling, for every version
checked (`3.9.11`, `3.9.16`, `3.10.3`). **This is an absence of a stated ceiling, not a positive
confirmation that `3.9.11` has been tested on JDK 25** — Maven's documented policy pattern simply
doesn't gate by upper JDK version the way Gradle's compatibility matrix does, so the absence is
itself consistent with "it works," but no official source states "Maven 3.9.11 is tested on JDK
25" in so many words. `3.9.11` is kept as the Plan's own candidate; this is the strongest
evidence reasonably obtainable without an actual run, which stays out of scope on this host.

### Minimum row — why `2.4.0`, not a technical floor below it

No official JetBrains statement sets a "minimum supported consumer" version below 2.4.0 for this
purpose, and I am not inventing one. What I found instead:

- **The compiler's own minimum RUNTIME JDK is a floor, not a ceiling, and was JDK 8 through every
  2.x release up to 2.4.x** — kotlinlang.org/docs/compatibility-guide-25.html (title: "Compatibility
  guide for Kotlin 2.5.x" — the page's own "25" means Kotlin 2.5.x, not JDK 25) states this floor is
  "raised from JDK 8 to JDK 17" only *starting with Kotlin 2.5.0* ("Running the compiler on a JDK
  earlier than 17 now results in a compilation error," with a temporary `-Xallow-pre-17-runtime-jdk`
  escape hatch). No page found states any *upper* JDK bound for running the compiler — ordinary JVM
  backward compatibility means every candidate version here runs fine on a JDK 25 host.
- **JetBrains' only current, dated "actively supported" release-line table** (kotlinlang.org/docs/
  releases.html, "Standard library security support," an 18-month-per-release-line policy that
  itself only started at Kotlin 2.4.0) lists exactly two active lines as of 2026-12-21: `2.4` (release
  2026-06-03, support ends 2027-12-03) and `2.5` (release 2026-12-02, support ends 2028-06-02). The
  policy is silent on anything older — it does not call 2.3.x or earlier EOL, it simply predates
  having any stated window at all. `2.4.0` is therefore the oldest version I can point to an actual,
  dated, currently-active JetBrains support statement for, rather than a version chosen by guesswork.
- `2.4.0` (and every release after `2.3.0`) can also emit genuine JVM target 25 bytecode (the
  capability kotlinlang.org/docs/whatsnew23.html's "Kotlin/JVM: Support for Java 25" section added at
  2.3.0 and carries forward), so this row happens to satisfy more than its own "consumption-only"
  requirement — that is a side effect of picking the real documented floor, not a reason to force an
  artificially older, undocumented version just to keep the two rows visually distinct.

### Current row — why `2.5.0`, and the real gap it exposes

`2.5.0` (released 2026-12-02) is the newest stable release line and is itself within the same
active support table above. It is also able to emit JVM target 25 bytecode (capability present since
2.3.0, per the same whatsnew23.html citation).

**The real, unresolved gap:** `kotlinx-coroutines-reactor`'s newest **stable** release is `1.11.0`
(published 2026-05-08 per github.com/Kotlin/kotlinx.coroutines/releases), and its actual published
Maven POM (repo1.maven.org, fetched directly) declares `org.jetbrains.kotlin:kotlin-stdlib:2.2.20`
and `io.projectreactor:reactor-core:3.4.1` as compile dependencies — i.e. it was built against Kotlin
`2.2.20`, which **cannot** itself emit JVM target 25 bytecode. The only coroutines release built
against anything in the `2.3.x` line is `1.12.0-rc01`, a **pre-release** (per the project's own
`CHANGES.md`: "Kotlin was updated to 2.3.21"), published 2026-12-18 — three days before this freeze.
**No stable or pre-release `kotlinx-coroutines-reactor` build yet targets Kotlin `2.4.x` or `2.5.x`
at all.** This means:

- The "current" row above uses `1.11.0` because it is the only *stable* artifact that exists, relying
  on Kotlin's general documented forward binary-compatibility promise (a newer compiler consuming a
  library built by an older one) to justify pairing it with a `2.5.0` consumer. **This is an inference
  from Kotlin's general compatibility policy, not a fetched statement about this exact pairing** — N03
  must verify it empirically (real compile + run), not assume it from this note.
  - **Fallback evidence, if N03's empirical check does NOT independently reproduce compatibility**: the
    one existing fetched confirmation that something in the `kotlinx-coroutines-reactor` family
    genuinely compiles against a `2.3.x`-line compiler is `1.12.0-rc01` against Kotlin `2.3.21` — a
    pre-release, and the only such evidence that exists anywhere right now. If N03 cannot get `1.11.0`
    to compile/run cleanly against `2.4.0`/`2.5.0`, the documented fallback is: downgrade the *current*
    row's Kotlin compiler to `2.3.21` (the exact version `1.12.0-rc01` was actually built against,
    the newest Kotlin line with ANY matching coroutines evidence at all) and use `1.12.0-rc01` itself,
    explicitly flagged as a pre-release dependency in the compatibility matrix output — never silently
    substitute it as if it were stable.
- Per the Plan's own decision protocol ("an unsupported compiler/toolchain combination is excluded
  before measurements... does not count as evidence against option (a), (b), or (c)"): if N03's real
  compile+run check finds `1.11.0` genuinely incompatible with `2.4.0`/`2.5.0` AND the `1.12.0-rc01`
  fallback is rejected as a pre-release dependency (a reasonable, defensible exclusion for anything
  that might ship as option (a)'s `appbase-kotlin` module), **there may currently be no supported
  "current" row at all for full target-25 emission plus a stable coroutines bridge** — record that
  outcome plainly in N03/N05 rather than forcing a row to exist. That is itself real, scoreable
  evidence bearing on options (a) vs. (b)/(c), not a blocker to freezing this protocol.

### Bytecode vs. runtime, both rows

Per Plan §N03, emitted bytecode target and JDK execution/consumption are verified as two separate
assertions, neither assumed from the other — unchanged from the original framing.

### Citations (primary sources, fetched directly 2026-12-21)

- kotlinlang.org/docs/whatsnew23.html, "Kotlin/JVM: Support for Java 25" — exact quote: "Starting
  with Kotlin 2.3.0, the compiler can generate classes containing Java 25 bytecode."
- kotlinlang.org/docs/compatibility-guide-25.html, "Raise the minimum required runtime JDK version
  to JDK 17 or later" (KT-88173) — minimum runtime JDK for the compiler raised from 8 to 17 starting
  at Kotlin 2.5.0; no upper-bound JDK statement found anywhere.
- kotlinlang.org/docs/releases.html, "Standard library security support" table and full release
  history — active support lines `2.4` (ends 2027-12-03) and `2.5` (ends 2028-06-02) as of
  2026-12-21; full dated release history for every 1.3.72–2.5.0 version.
- github.com/Kotlin/kotlinx.coroutines/ `CHANGES.md` (raw, master branch) — `1.11.0`: "Kotlin was
  updated to 2.2.20"; `1.12.0-rc01` (pre-release): "Kotlin was updated to 2.3.21"; no stable or
  pre-release entry for Kotlin 2.4.x/2.5.x found anywhere in the file.
- github.com/Kotlin/kotlinx.coroutines/releases — confirms `1.11.0` is the current "Latest" stable
  tag (released 2026-05-08); `1.12.0-rc01` (2026-12-18) is a pre-release, newer than `1.11.0`.
- repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-reactor/1.11.0/
  kotlinx-coroutines-reactor-1.11.0.pom (raw Maven POM, fetched directly) — declared compile
  dependencies: `kotlinx-coroutines-core-jvm:1.11.0`, `reactor-core:3.4.1`,
  `kotlinx-coroutines-reactive:1.11.0`, `kotlin-stdlib:2.2.20`.

## 7. Baseline consumers (this commit)

Two isolated, non-reactor, non-deploy fixtures under `spikes/P053-E3078/fixtures/`:
`maven-baseline/` and `gradle-kotlin-dsl/`. Both compile the same minimal Kotlin calls against the
12 real signatures in §2, using positional arguments only (per §2's named-argument finding).
Neither fixture is a Maven/Gradle module of the root reactor — see `ISOLATION.md`.

**Verification status of this commit:** source written, **not locally compiled** — the
2026-12-20 owner ruling bans all host builds/compiles; verification is the one epic-level hosted
CI dispatch, requested once this epic PR is ready for review, not per-commit.

## 8. Manifest-equality guard

`MANIFEST-BASELINE.md` records a checksum of the root POM, every module `pom.xml`'s
`<artifactId>`/`<parent>` block, the BOM, and any deploy/release profile. Required equality after
every N01–N03 commit; see that file for the current baseline and the check command.
