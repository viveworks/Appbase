# P053-E3078 friction ledger

Schema (PROTOCOL.md §4): `id | api/signature | reproduction | compiler/toolchain | frequency |
workaround | ownership | severity`. A row with an empty column is not a valid observation and
does not count toward the repetition rule (≥3 APIs, ≥2 modules, same root cause).

| id | api/signature | reproduction | compiler/toolchain | frequency | workaround | ownership | severity |
|---|---|---|---|---|---|---|---|
| F001 | `ReactiveR2dbcAccessor.query/update/inTransaction`, `ReactiveRedisAccessor.command/commandMany`, `NettyWebExchange.writeJson/writeStream` — every multi-arg public method/constructor on all 4 named classes | `spikes/P053-E3078/fixtures/maven-baseline/.../BaselineConsumer.kt` — every call site uses positional args; root `pom.xml` has no `maven-compiler-plugin` `<parameters>true</parameters>` (checked by direct grep, 2026-12-21) | N/A (javac flag, not Kotlin-version-dependent) | 4 modules, 11 of 12 named methods/constructors (all but the 0/1-arg `getData`/`delete`-style calls, which have no naming ambiguity to begin with) — meets repetition rule | None available without a repository-wide `-parameters` recompile of Appbase itself (out of scope for this spike per Spec boundaries) | Appbase surface (javac flag choice), not Kotlin language/stdlib | Medium (repeated boilerplate: every call site must use positional args and either trust the Javadoc or open source to know the Nth-argument's meaning; no semantic corruption, no missing-use-case — matches Plan's Medium definition exactly) |
| F002 | `NettyWebExchange.queryParam/header/cookie` | `appbase-java/appbase-bootstrap/appbase-bootstrap-reactor-netty/.../NettyWebExchange.java:114-129` — annotated `javax.annotation.Nullable` (method-level JSR-305 style), not a type-use/JSpecify `@Nullable` | N/A (annotation model, not Kotlin-version-dependent) | 1 module, 3 methods — **resolved below the repetition threshold, not just "not yet": direct grep of all 4 named classes (2026-12-21) confirms zero `@Nullable` occurrences in `ReactiveR2dbcAccessor`, `ReactiveRedisAccessor`, or `ReactiveZooKeeperAccessor` — this friction is confirmed isolated to 1 module, permanently, not pending** | Kotlin still sees these as platform types (`String!`) rather than `String?` unless the build adds `-Xjsr305=strict` or equivalent, which is a real, available mitigation (unlike F001) | Appbase surface (annotation choice) | **Low** (cosmetic per the Plan's rubric: a real, available workaround exists, confirmed not repeated, no semantic corruption) |
| F003 | `ReactiveZooKeeperAccessor.command`'s SAM parameter returns `java.util.concurrent.CompletionStage<T>`, not `Publisher`/`Mono`/`Flux` like every other named accessor's SAM (`ReactiveR2dbcAccessor.command`'s `Function<Connection,Publisher<T>>`, `inTransaction`'s `Function<ReactiveSqlSession,Publisher<T>>`, `ReactiveRedisAccessor.command`'s `Function<...,Mono<T>>`, `commandMany`'s `Function<...,Flux<T>>`) | `appbase-java/appbase-client/appbase-client-zookeeper/.../ReactiveZooKeeperAccessor.java:179` — `public <T> Mono<T> command(String op, Function<AsyncCuratorFramework, CompletionStage<T>> fn)`; `import java.util.concurrent.CompletionStage` at line 37, confirmed not a Reactor/Reactive-Streams type | N/A (API-shape finding, not Kotlin-version-dependent) | 1 API (`command`), 1 module — **below repetition threshold**, but scope-affecting regardless of threshold (see ownership/severity) | None needed for `kotlinx-coroutines-reactor` alone — a Kotlin consumer of this one method needs `kotlinx-coroutines-jdk8`'s `CompletionStage.await()` bridge instead, or `Mono.fromCompletionStage` (already used internally by this method, visible in its own source) to normalize it back to `Mono` before bridging with `awaitSingle()` | Appbase surface (mixed-type SAM choice across the 4 named classes) | **Not independently scoreable as friction severity (no repetition), but a real N02/N05 scope note: the Spec/Plan name only `kotlinx-coroutines-reactor` as the coroutine bridge; a complete idiomatic Kotlin consumer covering ALL 4 named classes needs `kotlinx-coroutines-jdk8` too (or must normalize every `CompletionStage` call site through `Mono.fromCompletionStage` first) — N02 must decide and record which approach it takes, not silently assume `kotlinx-coroutines-reactor` alone suffices** |

No row above is fabricated or inferred without a cited file:line or direct tool check; all three
were read from the real source (2026-12-21, F001/F002 during N01 setup, F003 during a live
re-verification sweep). N02's exact coroutine traces and N03's compatibility matrix will add
rows; nothing here is final until the `FREEZE.md` checksum covers it and no new rows are added
after a result is scored for a given row's root cause.

## Scope note (not a friction row): no builder exists in this sample's idiomatic call path — RULED 2026-12-21

**EA-EAP-Appbase ruling (2026-12-21T04:40:00Z): accept as a verified negative result. Do not
expand the checksum-frozen representative sample to internal configuration/YAML/driver-wiring
builders** — the merged Spec qualifies AC1 with "Representative Kotlin consumers," the frozen
Plan names the 4 public API paths, and forcing an internal builder in would weaken
representativeness and expand the frozen sample. Required evidence treatment (now applied): this
note stays as the explicit scope note; AC1's builder dimension traces as a **verified negative
result** — no public/idiomatic builder in the predeclared sample, not silently omitted; the real
`TextValue("reporting")` constructor call remains the executable source-shape evidence for that
dimension. **This does not generalize to "Appbase has no builders anywhere"** — the inventory
below is scoped to what's reachable from the 4 named classes' idiomatic call path only; builder
classes exist widely elsewhere in the tree (internal config/YAML-binding and driver-wiring, e.g.
`AppbaseCassandraSessionBuilder`), just not on this sample's path. Closed; not a blocker; does
not authorize broader API sampling. Proceeding with N01/N02.

The Spec's AC1 names "builders" as a dimension the predeclared sample must cover. Checked
directly (2026-12-21, `grep -rl "\.builder()" appbase-java/appbase-client/*/src/main/java`):
builder-pattern classes exist across the tree (`TextValueConfiguration`, `ClusterIdValueConfiguration`,
`AppbaseCassandraSessionBuilder`, and many `Default*ClientIntegrationServiceConfiguration`
classes), but every one of them is internal config/YAML-binding or driver-context-wiring
machinery — not something an application author calls directly in ordinary usage. Confirmed:
the real key type a Kotlin consumer actually constructs by hand (`TextValue`, used to key a
Redis/ZooKeeper client — see `appbase-client-r2dbc/README.md`'s own acquisition example) has a
plain 1-arg constructor, `new TextValue("reporting")`, no builder at all. So among the 4 named
classes' idiomatic call path, "builders" genuinely has nothing to exercise — not an oversight in
`BaselineConsumer.kt`, a property of the real surface. See the ruling directly above this note.
