# Appbase Tasks Quickstart (Reactor Netty)

A minimal external Maven project consuming the published `com.viveworks.appbase` `1.0.0`
coordinates from Maven Central (via the `appbase-bom`), not the Appbase reactor — a real Reactor
Netty embedded server exposing one Tasks REST resource backed by embedded JPA + H2. See
`TasksEndpoint.java` for the production route handlers and `TasksQuickstartSmokeTest.java` for
the plain-Java real-HTTP smoke test.

## Coroutine showcase (P09-E3078 N04)

`CoroutineShowcaseTest.kt` is an **example, not a supported adapter API.** It demonstrates driving
this same real server with `kotlinx-coroutines-reactor` (`awaitSingle`,
`withContext(ReactorContext(...))`) from Kotlin — Appbase does not ship, maintain, or guarantee
this bridge; it is one way an application author *could* use the real, public
`AppbaseRouteRegistry`/`NettyWebExchange` APIs with coroutines, nothing more. No existing
production Java file in this module (`Task.java`, `TasksEndpoint.java`) is modified by it.

Four deterministic assertions, each against the real running server (no mocks):

- **Cancellation** — cancelling the coroutine before a deliberately never-resolving route
  responds cancels the real underlying HTTP subscription (`doOnCancel`), with no sleep-based
  timing race: nothing but that cancellation can ever end the subscription.
- **Resource** — a real HTTP round trip through a server-side `Mono.usingWhen` releases its
  resource exactly once, mirroring `spikes/P053-E3078/fixtures/n02-coroutine-probes`'
  `ResourceCleanupProbes.kt` pattern, now exercised end-to-end over the network instead of
  in-process only.
- **Context** — a Reactor `Context` value entered via the coroutine's own
  `withContext(ReactorContext(...))` is read (`Mono.deferContextual`) while *building* the real
  request body, before anything leaves the process — `Context` itself never crosses the network;
  only the value it already resolved into real bytes does, and the real server's real response
  reflects exactly that value.
- **Error** — a request for a nonexistent task surfaces the real, already-proven 404
  (`TasksEndpoint`'s existing error path) deterministically through the coroutine bridge, not
  swallowed or hung.

Three test-only routes (`/tasks/slow`, `/tasks/with-resource`, `/tasks/echo-title`) are
registered directly in the test's own setup via the real, public `AppbaseRouteRegistry.route(...)`
API, purely to give these assertions something deterministic to exercise alongside the real
`/tasks`/`/tasks/item` routes `TasksEndpoint` already registers.

## Reproducing (clean checkout, Maven only)

This example has no Gradle build — it never did, and N04 does not add one (see
`spikes/P053-E3078/ISOLATION.md` §7 for why a parallel Gradle build was explicitly ruled out of
scope here). From a clean checkout:

```sh
mvn -f examples/tasks-quickstart-reactor-netty/pom.xml -q test
```

This resolves the real published `com.viveworks.appbase:1.0.0` coordinates (and, for the
coroutine showcase, `kotlin-stdlib`/`kotlinx-coroutines-reactor` `1.11.0`, test-scoped only) from
Maven Central — no local Appbase install is needed first, unlike the `spikes/P053-E3078` fixtures,
because this module deliberately depends on the *published* artifacts, not the in-repo
`2.0.0-SNAPSHOT` reactor.
