# P053-E3078 — Kotlin Integration Investigation spike

Appbase#3078 (epic), Spec+Plan PR #3088 (merged). This directory is the entire spike: **not** a
module, **not** published, **not** installed/deployed — see `ISOLATION.md` for the mechanical
proof. No production Kotlin module or Java API change lands here; the decision artifact this
investigation produces is a separately owner-accepted follow-on (Plan §"Decisions and tasks").

## Layout

- `PROTOCOL.md` — the frozen (once checksummed) sample/rubric/schema/decision protocol. Read
  this first; nothing else here is meaningful without it.
- `FRICTION-LEDGER.md` — every recorded friction observation, append-only.
- `MANIFEST-BASELINE.md` — the pre-fixture POM checksum guard and its check command.
- `ISOLATION.md` — mechanical (not narrative) proof the fixtures never touch the real reactor,
  BOM, or any deploy profile.
- `fixtures/maven-baseline/` — standalone Maven build, invoked with `-f`, never aggregated. See
  its own `README.md`.
- `fixtures/gradle-kotlin-dsl/` — standalone Gradle Kotlin-DSL build, invoked with
  `--project-dir`, never `include()`d from the root. See its own `README.md`.
- `N02-PREP.md` — real `AbstractReactiveAccessor` facts (error-identity remapping, cancel-safe
  resource cleanup, timeout/retry ordering) N02's coroutine traces need before they start.
- `fixtures/n02-coroutine-probes/` — N02's real `kotlinx-coroutines-reactor` bridge probes
  (`awaitSingle`/`awaitSingleOrNull`/`asFlow`), pinned to `PROTOCOL.md` §6's frozen Current row.
  See its own `README.md` for exactly what's covered so far versus genuinely pending.
- `fixtures/n03-compat-matrix/` — N03's Maven + Gradle min/current consumers (4 fixtures), one
  byte-identical source pinned to both frozen toolchain rows and both build tools. Structural
  scaffold only — see its own `README.md` for what still needs real execution (dependency
  resolution, ABI dumps).

## Prerequisites (both fixtures)

- JDK 25 on `JAVA_HOME` (matches the real Appbase `<release>`).
- The real Appbase Java artifacts (`appbase-client-r2dbc`, `appbase-client-redis`,
  `appbase-client-zookeeper`, `appbase-bootstrap-reactor-netty`, and their transitive deps)
  resolvable on the fixture's classpath. **This repository's own 2026-12-20 no-local-builds
  ruling means these fixtures are not locally compiled or run on this host** — verification is
  the one epic-level hosted CI dispatch, requested once the epic PR is ready for review. Anyone
  running this outside that constraint (e.g. a hosted CI job) needs a local `mvn install` of the
  root reactor first (SNAPSHOT `2.0.0-SNAPSHOT`, not published to any remote repo), then build
  each fixture against that local `~/.m2` artifact.
- Toolchain rows: see `PROTOCOL.md` §6 (frozen, checksum in `FREEZE.md`). Note this N01 baseline
  fixture pair intentionally uses a simpler, separate toolchain choice (Kotlin `2.2.21`, target
  21) for friction-finding only -- it is not the N03 min/current compatibility matrix, which must
  use §6's frozen rows (`2.4.0`/`2.5.0`, both with `kotlinx-coroutines-reactor 1.11.0`) and their
  documented fallback if that pairing doesn't hold up empirically.

## Reproducing

```sh
# Maven baseline (after a root `mvn install -DskipTests`, per the prerequisite above)
mvn -f spikes/P053-E3078/fixtures/maven-baseline/pom.xml -q compile

# Gradle Kotlin DSL baseline. gradle-wrapper.properties is pinned to 9.1.0 (PROTOCOL.md §6's
# 2026-12-21 correction: 8.14.3, the Plan's original candidate, cannot run on JDK 25 at all --
# neither daemon nor toolchain). The wrapper jar/script themselves are NOT committed (binary,
# and generating one is itself a real Gradle run this host doesn't do) -- generate them first,
# in hosted CI only, with a real Gradle 9.1.0+ install:
#   gradle wrapper --gradle-version 9.1.0 --project-dir spikes/P053-E3078/fixtures/gradle-kotlin-dsl
# then:
./gradlew --project-dir spikes/P053-E3078/fixtures/gradle-kotlin-dsl compileKotlin
```

Neither command has been run on this host (no local builds, see above). Both are now executed
for real by the `n01-n02-real-hosted-evidence` hosted CI job (`.github/workflows/ci-verify.yml`),
added per EA-Super's ruling that PR#67 stays held until real hosted N01/N02 execution evidence
lands green — see that job's evidence artifact for the actual compile output, not an assumption
of success.

## Limitations (so far, N01 only)

- Only the 4 named API groups are exercised; no other Appbase public surface is in scope (Spec
  boundary).
- The named-argument friction (`FRICTION-LEDGER.md` F001) is about this repository's own javac
  flags, not something an N05 recommendation can fix without a separate, out-of-scope,
  repository-wide `-parameters` change.
- The nullability friction (F002) is resolved **Low** (checked all 4 named classes; only
  `NettyWebExchange` uses `@Nullable`, below the Plan's repetition threshold permanently, not
  pending) — see `FRICTION-LEDGER.md`.
- F003 is **retracted** (2026-12-21, my own error caught on re-verification, not a Plan or
  owner mistake): `ReactiveZooKeeperAccessor.command` already returns `Mono<T>` to the caller,
  identical to every other named accessor — `CompletionStage` only appears in the type of the
  lambda the caller *supplies*, trivially satisfied by Curator's own `AsyncStage` (which already
  extends `CompletionStage`). No `kotlinx-coroutines-jdk8` is needed anywhere; there was no real
  decision for N02 to make here. See `FRICTION-LEDGER.md`'s retraction note for the full trace.
