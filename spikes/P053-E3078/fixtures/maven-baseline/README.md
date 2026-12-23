# P053-E3078 N01 baseline fixture — Maven

Standalone Maven project, `groupId com.viveworks.appbase.spike`, `artifactId
p053-e3078-maven-baseline`, `version 0.0.0-spike`. Not a module of the root reactor — see
`../../ISOLATION.md` for the mechanical proof and `../../MANIFEST-BASELINE.md` for the pre-fixture
checksum guard. Read `../../PROTOCOL.md` first; this fixture only makes sense against it.

## What this is

One Kotlin class, `BaselineConsumer`, with one function per named API in `PROTOCOL.md` §2,
each demonstrating the exact friction point it's logged for in `../../FRICTION-LEDGER.md`
(positional-only args from no `-parameters`, SAM-conversion/vararg interaction, the one
method-level `@Nullable` platform type). This is N01's friction-finding fixture, not N02's
coroutine-semantics fixture and not N03's compatibility matrix — it deliberately uses a simpler,
separate toolchain (Kotlin `2.2.21`, `jvmTarget 21`) for that reason; see the top-level
`README.md`'s Prerequisites section for why that's not a contradiction of the frozen `PROTOCOL.md`
§6 rows.

## Dependencies

`kotlin-stdlib:2.2.21` plus the 4 real Appbase modules this spike's named APIs come from, all at
`2.0.0-SNAPSHOT` (the root reactor's current version): `appbase-client-r2dbc`,
`appbase-client-redis`, `appbase-client-zookeeper`, `appbase-bootstrap-reactor-netty`.

## Toolchain

`kotlin-maven-plugin` with `jvmTarget=21` and `-Xjsr305=strict` (so the one JSR-305 `@Nullable`
finding, F002, actually surfaces as a Kotlin-visible platform-type warning rather than being
silently treated as unknown-nullability).

## Running

Per the repository's 2026-12-20 no-local-builds ruling, **this has not been run on this host.**
From the top-level `README.md`'s Reproducing section:

```sh
mvn -f spikes/P053-E3078/fixtures/maven-baseline/pom.xml -q compile
```

requires a local `mvn install -DskipTests` of the root reactor first, so the 4 named modules
resolve from `~/.m2` — this fixture is never aggregated into the root build and never published
anywhere.

## See also

- `../../PROTOCOL.md` — frozen sample/rubric/decision protocol (read first).
- `../../FRICTION-LEDGER.md` — the findings this fixture demonstrates.
- `../gradle-kotlin-dsl/README.md` — the Gradle-DSL sibling of this same fixture.
