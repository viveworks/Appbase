# P053-E3078 Kotlin Integration Investigation — Frozen Protocol (N01)

Status: **DRAFT, NOT YET CHECKSUMMED.** Two toolchain sub-items below are marked
`TO-CONFIRM`; this file freezes once those close and a checksum is recorded in
`FREEZE.md`. No N02–N05 result may be scored before that checksum lands
(Plan §"Pre-results sample and decision protocol").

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

## 6. Pinned toolchain rows

| Row | Kotlin | Coroutines/`kotlinx-coroutines-reactor` | Reactor | Gradle | Maven | JDK |
|---|---|---|---|---|---|---|
| **Minimum (consumption-only)** | `2.1.20` — TO-CONFIRM against an official JetBrains changelog (see note) | TO-CONFIRM | `3.6.8` (Plan) | `8.14.3` (Plan) | `3.9.11` (Plan) | `25` (run/consume only — this row is **not** required to emit JVM target 25 bytecode) |
| **Current (full target)** | `2.3.0` (confirmed: first stable Kotlin able to emit Java 25 bytecode; released 2025-12-16 — see citation) | TO-CONFIRM (must verify a `kotlinx-coroutines-reactor` release built against Kotlin ≥2.3.0; Plan's named `1.10.2` was built against Kotlin 2.1.0 and is almost certainly too old) | `3.6.8` (Plan) | `8.14.3` (Plan) | `3.9.11` (Plan) | `25` |

**Why this differs from the Plan's literal "current candidate row is Kotlin 2.2.21":** official
Kotlin documentation confirms Kotlin only gained the ability to *emit* Java 25 bytecode starting
at 2.3.0 (2.3.0-Beta2, announced 2025-12-16); 2.2.x (including 2.2.21) still falls back to
JVM target 24 with a compiler warning when asked for target 25
(github.com/gradle/gradle/issues/35204, observed on Kotlin 2.2.0). This is the same class of gap
Agent:26's H1 finding caught in the min row (1.4.20 vs target 25) — the Plan's own fix text
correctly anticipated it ("not automatically target 25... an unsupported compiler/toolchain
combination is excluded before measurements"), so 2.2.21 is excluded as the *current* row here,
consistent with that rule, not a deviation from it. 2.2.21 **may** still be usable as evidence for
the *minimum* row's consumption/execution claims (compiled to target 24, running on JDK 25,
calling into real target-25 Appbase classes — ordinary JVM forward compatibility, not blocked by
bytecode-version mismatch), but the minimum-row choice above (2.1.20) is kept provisionally
pending the TO-CONFIRM items so N02/N03 don't start on an unverified row.

**Bytecode vs. runtime, both rows:** per Plan §N03, emitted bytecode target and JDK
execution/consumption are verified as two separate assertions, neither assumed from the other.

**Citations (to be copied verbatim into `FREEZE.md` once this section closes):**
- kotlinlang.org "What's new in Kotlin 2.3.0" / blog.jetbrains.com/kotlin/2025/12/kotlin-2-3-0-released — Java 25 bytecode generation added at 2.3.0.
- github.com/gradle/gradle/issues/35204 — Kotlin 2.2.0 falls back to JVM_24 target with a warning when JVM target 25 is requested.
- kotlinlang.org/docs/compatibility-guide-25.html — Kotlin 2.5 compiler-JDK floor note (context only, not the basis for this row choice).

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
