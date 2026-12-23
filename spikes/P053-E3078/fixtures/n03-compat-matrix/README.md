# P053-E3078 N03 compatibility-matrix fixtures (Maven + Gradle, min/current)

Four standalone projects — `maven-min/`, `maven-current/`, `gradle-min/`, `gradle-current/` —
pinning `PROTOCOL.md` §6's frozen Minimum (Kotlin `2.4.0`) and Current (Kotlin `2.5.0`) toolchain
rows exactly, across both build tools named in the Plan's N03 deliverable ("Gradle Kotlin DSL
and Maven consumers"). Not modules of the root reactor — registered in `excluded_trees` under
`spikes/P053-E3078/fixtures` (see `../../ISOLATION.md` §5), same as every other fixture here.

## What this is, and its actual hosted-execution scope limit

`CompatConsumer.kt` is **byte-for-byte identical across all 4 fixtures** (confirmed via
`md5`/`md5sum`, not just "should be the same") — this is deliberate and is the point: the Plan's
N03 verification requires "Kotlin sources also recompile against the candidate for option (c),"
meaning source-compatibility is demonstrated by ONE unedited source file compiling under both
frozen rows AND both build tools, not by four different files that each happen to compile
separately. Unlike N01's `BaselineConsumer.kt` (plain Java interop only), this consumer exercises
the real named APIs together with the real `kotlinx-coroutines-reactor` bridge
(`awaitSingle`/`awaitSingleOrNull`), since N03's job is confirming the frozen
Kotlin/coroutines/Reactor/JDK combination as a whole.

**Covered by real hosted execution** (not the structural scaffold alone — see `../../ISOLATION.md`
§6 for the full corrected-run history): all 4 pinned toolchains, one shared source, dependency
declarations against the real 4 named Appbase modules. The Gradle fixtures' own Gradle version is
pinned via `gradle/wrapper/gradle-wrapper.properties` to `9.1.0` (copied from the N01
`gradle-kotlin-dsl` fixture's own Freeze 2 correction — JDK 25 needs `9.1.0` regardless of which
Kotlin row is in use; the wrapper jar/script themselves are not committed, same reason as that
fixture: generating one is itself a real Gradle run this host doesn't do). The hosted
`n03-compat-matrix-evidence` job's fourth, corrected run genuinely produced: the real resolved
dependency graph for each row (`mvn dependency:tree` / `gradle dependencies`) despite
`PROTOCOL.md` §6's documented gap (no stable or pre-release `kotlinx-coroutines-reactor` build yet
targets Kotlin 2.4.x/2.5.x directly) — all 4 rows resolved and **compiled successfully**; real
`javap -p -s` ABI dumps per row, with the Minimum-vs-Current ABI diff identical for both build
tools; real cross-row `jdeps` binary-linkage checks in both directions (Minimum-compiled class
against Current's runtime jars, and vice versa), both producing real class-dependency lines, not
an error string. None of this is the structural scaffold alone; it is real, hosted, exact-head
evidence.

**Not covered — a genuine, disclosed scope limit, not an execution gap:** this job verifies
dependency resolution, compilation, source-recompile identity, and ABI/binary-linkage evidence.
**It does not behaviorally execute a baseline-compiled client against the opposite runtime row**
(no stub implementations of the 3 real accessor interfaces/classes exist here to run against) —
`jdeps`'s symbol-resolution check is the empirical "run" evidence this job needs for binary
compatibility, not a substitute for actually invoking a baseline-row-compiled client's methods
while linked against the current row's runtime jars, or vice versa. Behavioral execution of the
coroutine bridge itself is N02's already-completed scope (`../n02-coroutine-probes/README.md`),
not N03's.

**Exactly what that gap means for these 4 poms, spelled out (fetched directly from Maven
Central, 2026-12-21):** `kotlinx-coroutines-reactor:1.11.0`'s own published POM declares
`kotlin-stdlib:2.2.20` and `reactor-core:3.4.1` as its compile dependencies — both older than
what each of these 4 fixtures declares directly (`kotlin-stdlib 2.4.0`/`2.5.0` via the Kotlin
plugin, `reactor-core 3.6.8` explicitly). Maven's standard nearest-declaration-wins conflict
resolution should let each fixture's own direct, depth-1 dependency override coroutines-reactor's
transitive, depth-2 one — this is the ordinary, well-documented Maven resolution rule, not a
guess specific to this case. **Confirmed, not just assumed:** the real `mvn dependency:tree`
output captured by the hosted job's fourth, corrected run shows exactly this — each Maven
fixture resolves its own declared `kotlin-stdlib`/`reactor-core` version, not
`kotlinx-coroutines-reactor`'s older transitive ones, and all 4 rows compiled successfully on
top of that resolution. The Gradle rows' own resolver mechanism is not independently established
by this evidence and is not inferred here.

## Toolchain

Minimum row (`maven-min/`, `gradle-min/`): Kotlin `2.4.0`. Current row (`maven-current/`,
`gradle-current/`): Kotlin `2.5.0`. All four: `kotlinx-coroutines-reactor 1.11.0`, `reactor-core
3.6.8`, JDK `25` — `PROTOCOL.md` §6's frozen rows exactly, including the documented real gap in
that section (both rows share the same coroutines/Reactor version because no newer build exists
yet for either Kotlin line, not by omission here). Maven `3.9.11`; Gradle `9.1.0`.

## Running

Per the repository's no-local-builds ruling, **none of the 4 fixtures have been run on this
host.** A bounded, PR-triggered hosted job now runs all 4 on every push to this PR that touches
this directory: `n03-compat-matrix-evidence` in `.github/workflows/ci-verify.yml`, authorized by
EA-EAP-Appbase 2026-12-21T14:48:27Z — see `../../ISOLATION.md` §6 for exactly what it provisions,
runs, and captures (dependency-resolution output, compile results, javap ABI dumps, cross-row
`jdeps` binary-compatibility checks). Its fourth, corrected run's real result: all 4 fixtures
resolve and compile successfully despite the dependency gap documented above, and both cross-row
`jdeps` directions produce real class-dependency lines, not an error.

For a manual/local reproduction, the same two build tools apply:

```sh
mvn -f spikes/P053-E3078/fixtures/n03-compat-matrix/maven-min/pom.xml -q compile
mvn -f spikes/P053-E3078/fixtures/n03-compat-matrix/maven-current/pom.xml -q compile

# Gradle wrapper jar/script generated first, in hosted CI only (see the gradle-kotlin-dsl N01
# fixture's README for the exact command), then:
./gradlew --project-dir spikes/P053-E3078/fixtures/n03-compat-matrix/gradle-min compileKotlin
./gradlew --project-dir spikes/P053-E3078/fixtures/n03-compat-matrix/gradle-current compileKotlin
```

the Maven fixtures require a local `mvn install -DskipTests` of the root reactor first (same
prerequisite as every other fixture here).

## See also

- `../../PROTOCOL.md` §6 — the frozen toolchain rows this fixture pins, including the real gap.
- `../../ISOLATION.md` §5 — the `excluded_trees` registration covering this and every fixture.
- `../maven-baseline/README.md` — N01's plain-Java-interop sibling fixture.
