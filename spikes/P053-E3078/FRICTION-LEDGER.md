# P053-E3078 friction ledger

Schema (PROTOCOL.md §4): `id | api/signature | reproduction | compiler/toolchain | frequency |
workaround | ownership | severity`. A row with an empty column is not a valid observation and
does not count toward the repetition rule (≥3 APIs, ≥2 modules, same root cause).

| id | api/signature | reproduction | compiler/toolchain | frequency | workaround | ownership | severity |
|---|---|---|---|---|---|---|---|
| F001 | `ReactiveR2dbcAccessor.query/update/inTransaction`, `ReactiveRedisAccessor.command/commandMany`, `NettyWebExchange.writeJson/writeStream` — every multi-arg public method/constructor on all 4 named classes | `spikes/P053-E3078/fixtures/maven-baseline/.../BaselineConsumer.kt` — every call site uses positional args; root `pom.xml` has no `maven-compiler-plugin` `<parameters>true</parameters>` (checked by direct grep, 2026-12-21) | N/A (javac flag, not Kotlin-version-dependent) | 4 modules, 11 of 12 named methods/constructors (all but the 0/1-arg `getData`/`delete`-style calls, which have no naming ambiguity to begin with) — meets repetition rule | None available without a repository-wide `-parameters` recompile of Appbase itself (out of scope for this spike per Spec boundaries) | Appbase surface (javac flag choice), not Kotlin language/stdlib | Medium (repeated boilerplate: every call site must use positional args and either trust the Javadoc or open source to know the Nth-argument's meaning; no semantic corruption, no missing-use-case — matches Plan's Medium definition exactly) |
| F002 | `NettyWebExchange.queryParam/header/cookie` | `appbase-java/appbase-bootstrap/appbase-bootstrap-reactor-netty/.../NettyWebExchange.java:114-129` — annotated `javax.annotation.Nullable` (method-level JSR-305 style), not a type-use/JSpecify `@Nullable` | N/A (annotation model, not Kotlin-version-dependent) | 1 module, 3 methods — **below the repetition threshold (needs ≥3 APIs across ≥2 modules)**, logged as a real finding but not yet scoreable as repeated; N02/N03 must check whether the other 3 named classes have any `@Nullable`-annotated return before this can be scored as repeated | Kotlin still sees these as platform types (`String!`) rather than `String?` unless the build adds `-Xjsr305=strict` or equivalent, which is a real, available mitigation (unlike F001) | Appbase surface (annotation choice) | Not yet scored — insufficient repetition evidence at this commit; carried forward, not dropped |

No row above is fabricated or inferred without a cited file:line or direct tool check; both were
read from the real source during N01 setup (2026-12-21). N02's exact coroutine traces and N03's
compatibility matrix will add rows; nothing here is final until the PROTOCOL.md checksum lands
and no new rows are added after a result is scored for a given row's root cause.
