# P053-E3078 — N02 prep notes (architecture facts, not friction findings)

Not part of the frozen `PROTOCOL.md` (no edit made there — this is a separate file precisely so
it never needs to touch that checksum). These are real, verified facts about how the 4 named
accessors are actually built, read directly from `AbstractReactiveAccessor` (the shared base all
4 extend), that N02's exact coroutine semantic traces must design around — otherwise N02 risks
mis-designing a trace and reporting a false "bug" in behavior that is deliberate.

Source: `appbase-java/appbase-client/appbase-client-core/.../reactive/AbstractReactiveAccessor.java`
(229 lines, read in full 2026-12-21).

## 1. Error identity is deliberately remapped before anything Kotlin ever sees it

Every `mono(...)`/`flux(...)` wrapper (the base every named accessor's public methods funnel
through) applies `.onErrorMap(this::mapError)` **before** `doOnError`/`doFinally`. Each concrete
accessor overrides `mapError` to its own exception type (`R2dbcAccessorException`,
`RedisAccessorException`, `ZooKeeperAccessorException` — confirmed by grep in the 3 accessor
files that override it). **This means N02's "upstream error identity is preserved" trace cannot
test for the raw driver exception type** (e.g. a raw `RedisCommandExecutionException`) — by the
time any Kotlin bridge (`awaitSingle()`, `asFlow()`) touches the `Mono`/`Flux`, the error has
already been remapped to the Appbase-specific exception, every time, by design. N02's traces
should assert the identity of the **mapped** exception (and, where relevant, that its `getCause()`
chain still reaches the original driver exception — not verified here, would need a real probe),
not the driver's own exception class.

## 2. Resource cleanup ties to `Mono.usingWhen`, which Reactor documents as cancel-safe

`ReactiveRedisAccessor.command`/`commandMany` and `ReactiveZooKeeperAccessor.command` all borrow
a pooled connection via `Mono.usingWhen(Mono.fromSupplier(borrow), ..., svc ->
Mono.fromRunnable(svc::finalizeOperation))`. Reactor's own `usingWhen` contract runs the cleanup
(`asyncComplete`/`asyncError`/`asyncCancel` resourceCleanup) on completion, error, **and**
cancellation — this is the correct mechanism for the Plan's N02 "resources close exactly once on
success/error/cancel" requirement, by construction, not something the spike needs to add. N02's
trace should assert `finalizeOperation` is called exactly once per subscription under each of
those 3 terminal conditions when driven through a coroutine (`awaitSingle()` cancellation must
actually propagate upstream and trigger Reactor's own cancel-path cleanup) — that propagation
itself is the thing worth probing, not whether cleanup exists at the Java level (it does).

## 3. Per-call `.timeout(...)` and optional `.retryWhen(...)` run before backpressure/error-map

Both `mono` and `flux` apply `.timeout(configuration.getTimeout())` then (if enabled)
`.retryWhen(retrySpec())` **before** `flux`'s `.onBackpressureBuffer(...)` and both methods'
`.onErrorMap(...)`. A coroutine consumer that cancels slowly (e.g. a suspended `awaitSingle()`
whose caller is itself cancelled mid-flight) interacts with this chain in the order above — worth
an explicit N02 trace for "cancel during an in-flight retry backoff window," since retry/backoff
is exactly the kind of in-between state a generic cancellation trace might skip over.

## 4. `fluxStream` is a DIFFERENT, lighter spine — not used by any of the 4 named APIs

`fluxStream` (for long-lived streams like a Kafka consumer) deliberately skips timeout, retry,
and per-op timer/span, per its own doc comment. None of the 4 named APIs in `PROTOCOL.md` §2 use
it (confirmed: `writeStream`/`commandMany`/`query` all go through `flux`, not `fluxStream`) — so
this spike's coroutine traces don't need to cover `fluxStream`'s different semantics. Flagged
only so a future reader doesn't assume `NettyWebExchange.writeStream`'s internal `Flux<T>` input
parameter shares `fluxStream`'s lighter cross-cutting (it doesn't; `writeStream` is Netty-side
code, not an `AbstractReactiveAccessor` subclass, and wasn't checked against this base at all).
