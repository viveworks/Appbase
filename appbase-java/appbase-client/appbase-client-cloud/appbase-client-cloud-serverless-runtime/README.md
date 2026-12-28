# appbase-client-cloud-serverless-runtime

The **container-free serverless hosting profile** for Appbase (P02-E03). It runs an Appbase
function without an embedded web container (no servlet API, no reactor-netty) and is a peer of
the `appbase-bootstrap-servlet*` / `appbase-bootstrap-reactor-netty` bootstraps, not a replacement
wired through them.

`appbase-bootstrap-serverless-core` is **not** a module or alias of this one -- the canonical name
is `appbase-client-cloud-serverless-runtime`, in the shared `appbase-client-cloud-serverless-*`
family (sibling to `appbase-client-cloud-aws` for the non-serverless cloud-client family).

## Scope (N01 of this epic)

This module currently ships the handler contract, the bootstrap lifecycle, and its real
`appbase-bootstrap-core` selection/configuration path:

- `AppbaseFunction<I, O>` -- the one handler contract every cloud runtime adapter (AWS Lambda, GCP
  Cloud Functions, Azure Functions -- N03) targets.
- `ServerlessFunctionLifecycle<I, O>` -- lazy, concurrency-safe, one-time initialization on first
  invocation; cached only on success (a failed cold start is never cached, so the next invocation
  retries bootstrap from scratch); a bounded `close()` that also waits out any in-flight
  initialization rather than detaching and leaking it; an explicit deadline check via
  `handle(input, Instant)` that fails closed with `FunctionDeadlineExceededException` rather than
  invoking a delegate past its budget. Built only via `ServerlessFunctionLifecycle.builder()` -- its
  managed-instance builder is the single supported construction path.
- `ServerlessFunctionConfiguration` / `ServerlessFunctionServiceFactory<I, O>` -- the real
  `appbase-bootstrap-core` selection/configuration path: `ServerlessFunctionServiceFactory`
  implements `AppbaseClientServiceFactory`, registers a default `ServerlessFunctionConfiguration`
  if the caller has not supplied one, and fails closed with `AppbaseException` -- before the
  caller's bootstrap factory is ever run -- if no configuration resolves. A direct caller not going
  through `AppbaseClientServices` can still use `ServerlessFunctionLifecycle.builder()` on its own.
- `FunctionTelemetry` -- no-op-by-default cross-cutting hooks (`onInitStart/Success/Failure`,
  `onInvokeStart/Complete/Failure`) that every runtime adapter reports into for the shared
  cold/warm/RSS benchmark harness (N02) to consume. Every hook is run through an internal
  containment wrapper: a throwing telemetry implementation can never poison initialization, replace
  a successful handler result or the original handler failure, or leave a waiter hanging.
- `FunctionBootstrapException` -- the single fail-closed signal: a bad factory, a null result, or
  any thrown exception from bootstrap always surfaces this, never a silent fallback.

Out of scope here (later tasks in this epic): the cold/warm/RSS benchmark harness (N02), the AWS/
GCP/Azure runtime adapters and packaging (N03), the GraalVM native-image decision (N04), and the
emulator/deployment/close-gate journeys (N05).

## Why lazy, not eager

Serverless cold starts are billed and measured. `ServerlessFunctionLifecycle` never calls its
factory until the first `handle(...)`, and at most once per successful cold start -- never once
per request, and never speculatively ahead of the first real invocation.

## Stacktest / Docker applicability

Not applicable. This module has no network dependency and no backend of its own to integration-
test against -- it is a pure, in-process concurrency/lifecycle primitive, fully covered by the
unit tests in `src/test`. A module-owned `infra/docker/` backend is relevant to the runtime
adapters (N03) that actually call a provider SDK or local emulator, not to this one.

## Dependency boundary

`appbase-core` (the universal transitive base of `appbase-bootstrap-core`) carries an unconditional
dependency on `jetty-servlet`/`jakarta.servlet-api` for its own, unrelated web-serving concerns.
This module's `pom.xml` excludes both on its `appbase-bootstrap-core` dependency, and the
`ban-container-dependencies` enforcer rule runs with `searchTransitive=true` -- the gate covers the
fully resolved dependency graph, not just this module's own direct declarations, so a future change
that reintroduces a container dependency through any transitive path fails the build.

A clean-graph enforcer pass alone cannot prove the rule actually catches a regression, only that
nothing currently violates it. `scripts/ci/container-dependency-mutation-test.sh` (run by this
repository's public contributor CI) adds a representative `jakarta.servlet-api` dependency and,
separately, a representative `reactor-netty-http` dependency directly to this module's own
`pom.xml`, re-runs the real enforcer rule against each, and fails the CI step unless both are
rejected; the pom is restored unconditionally afterward either way.

## Testing

`ServerlessFunctionLifecycleTest` covers: concurrent first invoke (factory runs exactly once
across contending callers), cached success vs. failed initialization (a failure is never cached;
later calls retry), cancellation (an interrupted waiter fails closed and restores the thread's
interrupt flag rather than hanging), fail-closed bootstrap selection (a null or throwing factory,
or a builder with no factory at all, never falls back silently), bounded `close()` (times out
rather than hanging on a wedged delegate), `close()` racing an in-flight initialization (waits for
it, closes the eventual delegate instead of leaking it, and permanently fails closed afterward
rather than permitting a second initialization), the admission-after-close race (a deterministic
test that forces closure to win the single admission slot first and proves the bootstrap factory
is never subsequently run, plus an unbiased concurrent stress test of the same race across many
iterations with no artificial scheduling bias), an already-passed deadline (never reaches the
delegate), independence across separate lifecycle instances built from different factories, hook
ordering, and one failure-injection test per telemetry phase proving a throwing hook is contained
rather than poisoning initialization or replacing a handler outcome.

`ServerlessFunctionConfigurationTest` covers the configuration builder's own fail-closed validation
(null, zero, and negative close bounds). `ServerlessFunctionServiceFactoryTest` covers the real
selection path against a mocked `AppbaseCoreServices`/`ConfigurationService`: registering a default
configuration only when one is absent, failing closed with `AppbaseException` before the caller's
bootstrap factory ever runs when no configuration resolves, and the resolved configuration's close
bound actually taking effect in the managed instance `create()` returns.
