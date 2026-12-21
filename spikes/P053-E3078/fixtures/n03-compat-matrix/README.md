# P053-E3078 N03 compatibility-matrix fixtures (Maven min/current)

Two standalone Maven projects, `maven-min/` and `maven-current/`, pinning `PROTOCOL.md` §6's
frozen Minimum (Kotlin `2.4.0`) and Current (Kotlin `2.5.0`) toolchain rows exactly. Not modules
of the root reactor — registered in `excluded_trees` under `spikes/P053-E3078/fixtures` (see
`../../ISOLATION.md` §5), same as every other fixture in this tree.

## What this is, and what it is not yet

`CompatConsumer.kt` is **byte-for-byte identical** between `maven-min/` and `maven-current/`
(confirmed via `diff`, not just "should be the same") — this is deliberate and is the point: the
Plan's N03 verification requires "Kotlin sources also recompile against the candidate for option
(c)," meaning source-compatibility is demonstrated by ONE unedited source file compiling under
BOTH frozen rows, not by two different files that each happen to compile separately. Unlike N01's
`BaselineConsumer.kt` (plain Java interop only), this consumer exercises the real named APIs
together with the real `kotlinx-coroutines-reactor` bridge (`awaitSingle`/`awaitSingleOrNull`),
since N03's job is confirming the frozen Kotlin/coroutines/Reactor/JDK combination as a whole.

**Currently covered:** the structural scaffold — two pinned toolchains, one shared source,
dependency declarations against the real 4 named Appbase modules.

**Not yet covered** (real, disclosed gaps — genuine N03 deliverables that need actual execution,
not fabricated here): dependency-resolution/lock output (what Maven actually resolves for each
row, given `PROTOCOL.md` §6's documented real gap — no stable or pre-release
`kotlinx-coroutines-reactor` build yet targets Kotlin 2.4.x/2.5.x at all, so what a real resolver
does with this exact dependency set is itself unverified, not assumed to "just work"); ABI
dumps/checks between the two rows; binary-compatibility results; whether either row's build
actually succeeds at all given that same documented gap. The Gradle Kotlin DSL half of N03's
"Gradle Kotlin DSL and Maven consumers" deliverable is not yet scaffolded — Maven-only so far.

## Toolchain

`maven-min/`: Kotlin `2.4.0`. `maven-current/`: Kotlin `2.5.0`. Both: `kotlinx-coroutines-reactor
1.11.0`, `reactor-core 3.6.8`, JDK `25`, Maven `3.9.11` — `PROTOCOL.md` §6's frozen rows exactly,
including the documented real gap in that section (both rows share the same coroutines/Reactor
version because no newer build exists yet for either Kotlin line, not by omission here).

## Running

Per the repository's no-local-builds ruling, **neither fixture has been run on this host.**

```sh
mvn -f spikes/P053-E3078/fixtures/n03-compat-matrix/maven-min/pom.xml -q compile
mvn -f spikes/P053-E3078/fixtures/n03-compat-matrix/maven-current/pom.xml -q compile
```

both require a local `mvn install -DskipTests` of the root reactor first (same prerequisite as
every other fixture here), and both need running in a real hosted environment to actually know
whether they succeed, given `PROTOCOL.md` §6's documented dependency gap.

## See also

- `../../PROTOCOL.md` §6 — the frozen toolchain rows this fixture pins, including the real gap.
- `../../ISOLATION.md` §5 — the `excluded_trees` registration covering this and every fixture.
- `../maven-baseline/README.md` — N01's plain-Java-interop sibling fixture.
