# P053-E3078 friction ledger

Schema (PROTOCOL.md §4): `id | api/signature | reproduction | compiler/toolchain | frequency |
workaround | ownership | severity`. A row with an empty column is not a valid observation and
does not count toward the repetition rule (≥3 APIs, ≥2 modules, same root cause).

| id | api/signature | reproduction | compiler/toolchain | frequency | workaround | ownership | severity |
|---|---|---|---|---|---|---|---|
| F001 | `ReactiveR2dbcAccessor.query/update/inTransaction`, `ReactiveRedisAccessor.command/commandMany`, `NettyWebExchange.writeJson/writeStream` — every multi-arg public method/constructor on all 4 named classes | `spikes/P053-E3078/fixtures/maven-baseline/.../BaselineConsumer.kt` — every call site uses positional args; root `pom.xml` has no `maven-compiler-plugin` `<parameters>true</parameters>` (checked by direct grep, 2026-12-21) | N/A (javac flag, not Kotlin-version-dependent) | 4 modules, 11 of 12 named methods/constructors (all but the 0/1-arg `getData`/`delete`-style calls, which have no naming ambiguity to begin with) — meets repetition rule | None available without a repository-wide `-parameters` recompile of Appbase itself (out of scope for this spike per Spec boundaries) | Appbase surface (javac flag choice), not Kotlin language/stdlib | Medium (repeated boilerplate: every call site must use positional args and either trust the Javadoc or open source to know the Nth-argument's meaning; no semantic corruption, no missing-use-case — matches Plan's Medium definition exactly) |
| F002 | `NettyWebExchange.queryParam/header/cookie` | `appbase-java/appbase-bootstrap/appbase-bootstrap-reactor-netty/.../NettyWebExchange.java:114-129` — annotated `javax.annotation.Nullable` (method-level JSR-305 style), not a type-use/JSpecify `@Nullable` | N/A (annotation model, not Kotlin-version-dependent) | 1 module, 3 methods — **resolved below the repetition threshold, not just "not yet": direct grep of all 4 named classes (2026-12-21) confirms zero `@Nullable` occurrences in `ReactiveR2dbcAccessor`, `ReactiveRedisAccessor`, or `ReactiveZooKeeperAccessor` — this friction is confirmed isolated to 1 module, permanently, not pending** | Kotlin still sees these as platform types (`String!`) rather than `String?` unless the build adds `-Xjsr305=strict` or equivalent, which is a real, available mitigation (unlike F001) | Appbase surface (annotation choice) | **Low** (cosmetic per the Plan's rubric: a real, available workaround exists, confirmed not repeated, no semantic corruption) |
| F003 | `ReactiveZooKeeperAccessor.command`'s SAM parameter type is `Function<AsyncCuratorFramework, CompletionStage<T>>`, mentioning `CompletionStage` where every other named accessor's SAM mentions a Reactive-Streams type directly | `appbase-java/appbase-client/appbase-client-zookeeper/.../ReactiveZooKeeperAccessor.java:179` — `public <T> Mono<T> command(String op, Function<AsyncCuratorFramework, CompletionStage<T>> fn)`, body: `return mono(op, () -> Mono.usingWhen(..., svc -> Mono.fromCompletionStage(() -> fn.apply(...)), ...));` | N/A (API-shape, not Kotlin-version-dependent) | 1 API, 1 module — below repetition threshold | **N/A — see retraction below** | Appbase surface | **RETRACTED 2026-12-21, see note below — not a real friction** |

**F003 retracted 2026-12-21 — my own earlier error, caught on re-verification, not a Plan or
owner mistake.** The method's caller-facing return type is `Mono<T>`, identical to every other
named accessor — confirmed directly from the body above: `fn`'s `CompletionStage<T>` result is
immediately normalized via `Mono.fromCompletionStage(...)` *inside* the method, before the
caller ever sees anything. `CompletionStage` only appears in the type of the lambda the *caller
supplies as input* (`fn`), not in anything the caller receives back. A Kotlin consumer writes
`accessor.command("op") { curator -> curator.checkExists().forPath("/foo") }` and gets `Mono<T>`
back exactly like every other named API — no bridging needed, because Curator's own
`AsyncStage<T>` (what every `AsyncCuratorFramework` operation actually returns) already extends
`CompletionStage<T>`, so the lambda body needs no conversion at all. My earlier claim that a
Kotlin consumer needs `kotlinx-coroutines-jdk8` or must manually call `Mono.fromCompletionStage`
was wrong — I had read the method's own internal implementation detail and mistakenly attributed
it to the caller's obligation, rather than tracing all the way through to what the caller
actually receives. There is no decision for N02 to make here; this row is retracted, not merely
downgraded. Everywhere this claim was repeated (top-level `README.md`, the N02 fixture's
`README.md`, prior PR comments and outbox reports) is being corrected in the same commit as this
retraction, flagged as a self-caught correction, not left to look settled.

No row above is fabricated or inferred without a cited file:line or direct tool check; F001/F002
were read from the real source during N01 setup; F003 was read from the real source twice --
once during a live re-verification sweep (where the error was introduced by stopping the trace
one step too early) and again on 2026-12-21 while re-examining it carefully for N02 work, which
is when the error was caught and retracted. N02's exact coroutine traces and N03's compatibility
matrix will add rows; nothing here is final until the `FREEZE.md` checksum covers it and no new
rows are added after a result is scored for a given row's root cause.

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
