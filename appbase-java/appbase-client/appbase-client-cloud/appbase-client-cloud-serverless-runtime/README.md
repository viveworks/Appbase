# appbase-client-cloud-serverless-runtime

The **container-free serverless hosting profile** for Appbase (P02-E03). It runs an Appbase
function without an embedded web container (no servlet API, no reactor-netty) and is a peer of
the `appbase-bootstrap-servlet*` / `appbase-bootstrap-reactor-netty` bootstraps, not a replacement
wired through them.

`appbase-bootstrap-serverless-core` is **not** a module or alias of this one -- the canonical name
is `appbase-client-cloud-serverless-runtime`, in the shared `appbase-client-cloud-serverless-*`
family (sibling to `appbase-client-cloud-aws` for the non-serverless cloud-client family).

## Scope (N01 of this epic)

This module currently ships the handler contract and the bootstrap lifecycle only:

- `AppbaseFunction<I, O>` -- the one handler contract every cloud runtime adapter (AWS Lambda, GCP
  Cloud Functions, Azure Functions -- N03) targets.
- `ServerlessFunctionLifecycle<I, O>` -- lazy, concurrency-safe, one-time initialization on first
  invocation; cached only on success (a failed cold start is never cached, so the next invocation
  retries bootstrap from scratch); bounded `close()`; an explicit deadline check via
  `handle(input, Instant)` that fails closed with `FunctionDeadlineExceededException` rather than
  invoking a delegate past its budget.
- `FunctionTelemetry` -- no-op-by-default cross-cutting hooks (`onInitStart/Success/Failure`,
  `onInvokeStart/Complete/Failure`) that every runtime adapter reports into for the shared
  cold/warm/RSS benchmark harness (N02) to consume.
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

## Testing

`ServerlessFunctionLifecycleTest` covers: concurrent first invoke (factory runs exactly once
across contending callers), cached success vs. failed initialization (a failure is never cached;
later calls retry), cancellation (an interrupted waiter fails closed and restores the thread's
interrupt flag rather than hanging), fail-closed bootstrap selection (a null or throwing factory
never falls back silently), bounded `close()` (times out rather than hanging on a wedged
delegate), an already-passed deadline (never reaches the delegate), independence across separate
lifecycle instances built from different factories (a config/dependency change between cold
starts never leaks state from one instance into another), and telemetry hook ordering.
